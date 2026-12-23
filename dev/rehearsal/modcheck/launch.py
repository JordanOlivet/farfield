"""Launches the game for one pair and scene, and collects what the run left."""
import os
import re
import shutil
import socket
import subprocess
import time
from dataclasses import dataclass, field
from pathlib import Path

from modcheck.aside import Aside, remove
from modcheck.pair import Kit, Pair, read_properties, split_versions, with_keys

WORLD = 'mod-check'
PORT = 25565
# Held while a run or a restore works, by any checkout; the system frees it when the process dies.
LOCK_PORT = 47625
SERVER_START_SECONDS = 600
PRODUCTION_EXIT_SECONDS = 120
GAME_EXIT_SECONDS = 60
GAME_WAIT_SECONDS = 30 * 60
OPTIONS = {'renderDistance': '8', 'overrideWidth': '0', 'overrideHeight': '0'}
SETTINGS = {'performance_logs': 'true', 'fog': 'true', 'fog_distance': '4096'}
# The loaders' own dialogs: the game then waits for a click, and no scene ever starts.
NEVER_STARTS = re.compile(r'Incompatible mods found|Missing or unsupported mandatory dependencies|'
                          r'Mod loading has failed|Failed to start the minecraft server|BUILD FAILED')


class RunFailed(Exception):
    pass


@dataclass
class Run:
    root: Path
    pair: Pair
    scene: Path
    out: Path
    kit: Kit
    world: str | None = None
    seed: str | None = None
    options: dict = field(default_factory=dict)
    settings: dict = field(default_factory=dict)
    server_properties: dict = field(default_factory=dict)
    timeout: int = 600
    keep_world: bool = False

    @property
    def work(self):
        return self.root / 'runs/mod-check'

    @property
    def backup(self):
        """One for all pairs: two of them can share a versions file."""
        return self.work / 'backup'

    def world_source(self, saves):
        """The world to copy: a save of the run dir by its name, any folder by its path, or the dev template."""
        if self.seed is not None:
            return None
        if self.world is None:
            if self.pair.mc == '1.20.1':
                raise RunFailed('1.20.1 cannot open the test world of dev/: give --world or --new-world')
            source = self.root / 'dev/client/saves/farfield-test'
        else:
            source = Path(self.world) if re.search(r'[/\\]', self.world) else Path(saves, self.world)
        if not (source / 'level.dat').exists():
            raise RunFailed(f'no world in {source}')
        return source

    def write_scene(self, *first_lines):
        file = self.out / 'run.cmd'
        file.write_text('\n'.join([*first_lines, self.scene.read_text('utf-8')]), 'utf-8', newline='\n')
        return file

    def rehearsal_dir(self):
        file = self.root / 'local.properties'
        folder = read_properties(file.read_text('utf-8')).get('rehearsal.dir') if file.exists() else None
        if not folder or not Path(folder, 'scripts/run-commands.sh').exists():
            raise RunFailed('rehearsal.dir in local.properties must name a Rehearsal checkout')
        return Path(folder)


def check(run, play):
    """Raises what would stop the run later, before anything is launched or moved."""
    git_bash()
    run.rehearsal_dir()
    run.kit.mod_ids(run.pair.loader)
    if play is dev_server_and_client:
        run.world_source(run.pair.server_dir(run.root))
        return
    run.world_source(run.pair.client_dir(run.root) / 'saves')
    if play is production_client:
        if run.pair != Pair('forge', '1.20.1'):
            raise RunFailed('--production runs forge:1.20.1 only')
        production_jars(run)


def dev_client(run):
    game = run.pair.client_dir(run.root)
    source = run.world_source(game / 'saves')
    aside = Aside(run.backup)
    aside.start()
    before = names_in(game)
    try:
        arguments = prepare_versions(run, aside)
        prepare_client(run, game, aside)
        first_lines = []
        aside.take(game / 'saves' / WORLD)
        if source:
            copy_world(source, game / 'saves' / WORLD)
            arguments.append(f'-PquickPlay={WORLD}')
        else:
            first_lines.append(f'world {WORLD} create {run.seed}')
        play(run, game, arguments, run.write_scene(*first_lines))
        if run.keep_world:
            copy_world(game / 'saves' / WORLD, run.out / 'world')
    finally:
        put_back(aside)
        tell_new(game, before)


def dev_server_and_client(run):
    """A dev server on the world, and a dev client that joins it as the operator Dev."""
    server, client = run.pair.server_dir(run.root), run.pair.client_dir(run.root)
    source = run.world_source(server)
    aside = Aside(run.backup)
    aside.start()
    before = {game: names_in(game) for game in (server, client)}
    try:
        arguments = prepare_versions(run, aside)
        prepare_client(run, client, aside)
        # What the client stored of an earlier server at this address.
        aside.take(client / 'farfield/servers')
        for name in ('config', 'mods', 'server.properties', WORLD):
            aside.take(server / name)
        lay_kit(run, server)
        wanted = {'level-name': WORLD, 'server-port': str(PORT)}
        if source:
            copy_world(source, server / WORLD)
        else:
            wanted['level-seed'] = run.seed
        template = (run.root / 'dev/server/server.properties').read_text('utf-8')
        write_ascii(server / 'server.properties', with_keys(template, wanted | run.server_properties, '='))
        with DevServer(run, server, arguments):
            play(run, client, [*arguments, f'-PquickPlayServer=localhost:{PORT}', '-PclientUsername=Dev'],
                 run.write_scene())
        if run.keep_world:
            copy_world(server / WORLD, run.out / 'world')
    finally:
        put_back(aside)
        for game, names in before.items():
            tell_new(game, names)


def production_client(run):
    """A Forge 1.20.1 client as players have it, in a run dir of its own: nothing to put back."""
    game = run.work / 'production' / run.pair.name
    source = run.world_source(run.pair.client_dir(run.root) / 'saves')
    if game.exists():
        remove(game)
    write_client_files(run, game)
    for jar in production_jars(run):
        shutil.copy2(jar, game / 'mods')
    if source:
        copy_world(source, game / 'saves' / WORLD)
    versions = read_properties(versions_file(run).read_text('utf-8')) | run.kit.versions
    scene = run.write_scene(f'world {WORLD}' + ('' if source else f' create {run.seed}'))
    started = time.time()
    client = subprocess.Popen([git_bash(), as_bash(run.root / 'dev/rehearsal/prod-client.sh'),
                               f'forge:{run.pair.mc}-{versions["forge_version"]}', as_bash(game), as_bash(scene),
                               str(run.timeout)])
    try:
        code = client.wait(run.timeout + PRODUCTION_EXIT_SECONDS)
    except subprocess.TimeoutExpired:
        code = 'none, the client did not close'
    finally:
        if client.poll() is None:
            # The launcher first: one that still downloads would start the game later.
            kill_tree(client)
            close_game(run, game, started)
    collect(run, game, started)
    if run.keep_world:
        copy_world(game / 'saves' / WORLD, run.out / 'world')
    if code:
        raise RunFailed(f'prod-client.sh exit {code}, see {game / "launch.log"}')


def production_jars(run):
    newest = []
    for folder, name in ((run.root, 'farfield'), (run.rehearsal_dir(), 'rehearsal')):
        jars = list((folder / 'output').glob(f'{name}-{run.pair.name}-*.jar'))
        if not jars:
            raise RunFailed(f'no {name}-{run.pair.name}-*.jar in {folder / "output"}: build it first')
        newest.append(max(jars, key=lambda jar: jar.stat().st_mtime))
    return newest


def prepare_versions(run, aside):
    """Pins the kit's versions; returns the Gradle arguments that carry the rest."""
    file = versions_file(run)
    text = file.read_text('utf-8')
    in_file, as_arguments = split_versions(run.kit.versions, text)
    if in_file:
        aside.take(file)
        file.write_text(with_keys(text, in_file, '='), 'utf-8', newline='\n')
    return [f'-P{key}={value}' for key, value in as_arguments.items()]


def versions_file(run):
    return run.root / 'versions' / f'{run.pair.mc}.properties'


def prepare_client(run, game, aside):
    for name in ('config', 'mods', 'options.txt', 'rehearsal', 'shaderpacks'):
        aside.take(game / name)
    write_client_files(run, game)


def write_client_files(run, game):
    """The same start on every machine: the options of dev/, the kit's config, Farfield's keys."""
    lay_kit(run, game)
    options = (run.root / 'dev/client/options.txt').read_text('utf-8')
    (game / 'options.txt').write_text(with_keys(options, OPTIONS | run.options, ':'), 'utf-8', newline='\n')
    settings = game / 'config/farfield-client.properties'
    text = settings.read_text('utf-8') if settings.exists() else ''
    write_ascii(settings, with_keys(text, SETTINGS | run.settings, '='))


def lay_kit(run, game):
    (game / 'mods').mkdir(parents=True, exist_ok=True)
    (game / 'config').mkdir(exist_ok=True)
    for name in ('config', 'shaderpacks'):
        if part := run.kit.part(name):
            shutil.copytree(part, game / name, dirs_exist_ok=True)
    # A Forge dev run has Mojang's names: its jars go through the init script that remaps them.
    if run.pair.loader != 'forge' or run.work in game.parents:
        for jar in run.kit.mods:
            shutil.copy2(jar, game / 'mods')


def write_ascii(file, text):
    # The game's readers take the first key of a file with a byte order mark for another key.
    file.write_text(text, 'ascii', newline='\n')


def copy_world(source, target):
    shutil.copytree(source, target, ignore=shutil.ignore_patterns('session.lock'))


def remap_script(run):
    """The init script that puts the kit's jars in the Forge dev run, remapped."""
    flat = run.work / 'forge-flat'
    if flat.exists():
        remove(flat)
    flat.mkdir(parents=True)
    names = [f'kit{index}' for index, _ in enumerate(run.kit.mods)]
    for name, jar in zip(names, run.kit.mods):
        shutil.copy2(jar, flat / f'{name}-1.jar')
    dependencies = '\n'.join(f"            p.dependencies.add('modRuntimeOnly', 'modcheck:{name}:1')" for name in names)
    script = run.work / 'forge-mods.init.gradle'
    script.write_text(f"""allprojects {{ p ->
    if (p.path == ':forge:{run.pair.mc}') {{
        p.afterEvaluate {{
            p.repositories {{
                flatDir {{
                    name = 'ModCheck'
                    dirs '{flat.as_posix()}'
                    content {{ includeGroup 'modcheck' }}
                }}
            }}
{dependencies}
        }}
    }}
}}
""", 'utf-8', newline='\n')
    return script


def gradle(run, task, arguments, log, **options):
    command = [str(run.root / 'gradlew.bat')]
    if run.pair.loader == 'forge' and run.kit.mods:
        command += ['-I', str(remap_script(run))]
    command += [f':{run.pair.loader}:{task}', f'-Pmc={run.pair.mc}', *arguments, '--no-daemon', '--console', 'plain']
    return subprocess.Popen(command, cwd=run.root, stdout=log, stderr=subprocess.STDOUT, **options)


def play(run, game, arguments, scene):
    """Runs the scene in a dev client; returns once the game and Gradle are gone."""
    started = time.time()
    gradle_log = run.out / 'client-gradle.log'
    failure = 'interrupted'
    with open(gradle_log, 'wb') as log:
        client = gradle(run, 'runClient', [*arguments, '-PagentWindow=minimized'], log, stdin=subprocess.DEVNULL)
        commands = None
        try:
            commands = start_scene(run, game, scene)
            failure = follow(client, commands, gradle_log)
        finally:
            if commands and commands.poll() is None:
                kill_tree(commands)
            end_game(run, game, client, started, failure)
            collect(run, game, started)
    if failure:
        raise RunFailed(f'{failure}, see {gradle_log}')


def start_scene(run, game, scene):
    # Rehearsal's own script, not dev/rehearsal/run-commands.sh: that one ends with `exec`, which
    # leaves on Windows a process no longer below this one, out of kill_tree's reach.
    return subprocess.Popen([git_bash(), as_bash(run.rehearsal_dir() / 'scripts/run-commands.sh'), as_bash(game),
                             as_bash(scene), str(run.timeout)],
                            env=os.environ | {'REHEARSAL_FLIGHTS': as_bash(run.root / 'dev/rehearsal/flights')})


def follow(client, commands, gradle_log):
    """Waits for the scene's end; returns why it failed, or None."""
    gone_since = None
    while commands.poll() is None:
        stopped = NEVER_STARTS.search(gradle_log.read_text('utf-8', 'replace'))
        if stopped:
            return stopped.group()
        # run-commands.sh sees a crash by itself within seconds, and says more about it.
        if client.poll() is not None:
            gone_since = gone_since or time.monotonic()
            if time.monotonic() - gone_since > 8:
                return 'the client ended before the scene did'
        time.sleep(2)
    return f'run-commands.sh exit {commands.returncode}' if commands.returncode else None


def end_game(run, game, process, started, failure):
    """Waits for a game that was told to quit; closes one that was not, or that stays."""
    if not failure:
        try:
            process.wait(GAME_EXIT_SECONDS)
            return
        except subprocess.TimeoutExpired:
            print(f'the game of {game} did not close by itself')
    # Gradle gone does not mean the game is: a killed Gradle leaves its game running. And a
    # Gradle that still builds would start the game on the files put back.
    if process.poll() is None:
        kill_tree(process)
    close_game(run, game, started)


def close_game(run, game, started):
    subprocess.call(['powershell', '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File',
                     str(run.rehearsal_dir() / 'scripts/close-game.ps1'), '-Root', str(game),
                     '-Since', str(int(started))])


def kill_tree(process):
    # Git's bash.exe and gradlew.bat only start another process: killing them alone leaves it.
    subprocess.call(['taskkill', '/T', '/F', '/PID', str(process.pid)], stdout=subprocess.DEVNULL)
    process.wait()


def collect(run, game, started):
    shots = sorted((game / 'rehearsal/shots').glob('*.png'))
    logs = ['latest.log', 'debug.log'] if run.pair.loader == 'forge' else ['latest.log']
    for file in [*(game / 'logs' / name for name in logs), game / 'rehearsal/outbox.jsonl', *shots,
                 *(game / 'crash-reports').glob('*.txt')]:
        # A run that never started leaves the log of the one before it.
        if file.exists() and file.stat().st_mtime >= started - 1:
            shutil.copy2(file, run.out)


class DevServer:
    def __init__(self, run, game, arguments):
        self.run, self.game, self.arguments = run, game, arguments
        self.gradle_log = run.out / 'server-gradle.log'

    def __enter__(self):
        self.started = time.time()
        self.log = open(self.gradle_log, 'wb')
        self.process = gradle(self.run, 'runServer', self.arguments, self.log, stdin=subprocess.PIPE)
        try:
            self._wait_until_ready()
        except BaseException:
            self._stop()
            raise
        print(f'server ready after {time.time() - self.started:.0f} s')
        return self

    def __exit__(self, *_error):
        self._stop()

    def _wait_until_ready(self):
        while True:
            text = self.gradle_log.read_text('utf-8', 'replace')
            if 'Done (' in text:
                return
            stopped = NEVER_STARTS.search(text)
            if stopped or self.process.poll() is not None:
                reason = stopped.group() if stopped else 'the server ended'
                raise RunFailed(f'{reason}, see {self.gradle_log}')
            if time.time() - self.started > SERVER_START_SECONDS:
                raise RunFailed(f'server not ready after {SERVER_START_SECONDS} s, see {self.gradle_log}')
            time.sleep(2)

    def _stop(self):
        try:
            if self.process.poll() is None:
                self.process.stdin.write(b'stop\n')
                self.process.stdin.flush()
                self.process.wait(120)
            else:
                # A Gradle that was killed leaves its server running.
                close_game(self.run, self.game, self.started)
        except (OSError, subprocess.TimeoutExpired) as error:
            print(f'the server did not stop by itself ({error})')
            end_game(self.run, self.game, self.process, self.started, 'did not stop')
        finally:
            self.log.close()
            log = self.game / 'logs/latest.log'
            if log.exists() and log.stat().st_mtime >= self.started - 1:
                shutil.copy2(log, self.run.out / 'server.log')


def put_back(aside):
    aside.restore()
    print('run dir put back')


def names_in(game):
    return {path.name for path in game.glob('*')}


def tell_new(game, before):
    """Left there: the game's own files of a first launch look the same as a mod's."""
    new = sorted(names_in(game) - before)
    if new:
        print(f'new in {game}, left there: {", ".join(new)}')


def lock():
    """Keeps two runs, or a run and a restore, from working at the same time on this machine."""
    held = socket.socket()
    try:
        held.bind(('127.0.0.1', LOCK_PORT))
    except OSError as error:
        held.close()
        raise RunFailed(f'another mod-check works on this machine ({error})') from error
    return held


def running_games(root):
    result = subprocess.run(['powershell', '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File',
                             str(Path(root, 'dev/rehearsal/game-jvms.ps1'))],
                            capture_output=True, text=True, check=True)
    return result.stdout.strip()


def wait_until_free(root):
    """The PC is shared: waits for another session's game to close."""
    deadline = time.monotonic() + GAME_WAIT_SECONDS
    said = None
    while games := running_games(root):
        if time.monotonic() > deadline:
            raise RunFailed(f'a game still runs after {GAME_WAIT_SECONDS // 60} min:\n{games}')
        if games != said:
            print(f'waiting for a game to close:\n{games}', flush=True)
            said = games
        time.sleep(20)


def git_bash():
    # `bash` alone finds the one of WSL in System32, where no Windows path works.
    git = subprocess.run(['git', '--exec-path'], capture_output=True, text=True, check=True).stdout.strip()
    bash = Path(git).parents[2] / 'bin/bash.exe'
    if not bash.exists():
        raise RunFailed(f'no Git Bash at {bash}')
    return os.fspath(bash)


def as_bash(path):
    return Path(path).as_posix()
