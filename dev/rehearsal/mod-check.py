# /// script
# requires-python = ">=3.12"
# dependencies = ["pillow==12.2.0"]
# ///
"""Checks Farfield beside another mod: one game per loader and Minecraft version,
the same scene in each, then the evidence and a sheet of the captures.

    uv run dev/rehearsal/mod-check.py run <scene.cmd> <loader>:<mc>... [--kit <dir>]
    uv run dev/rehearsal/mod-check.py report <out dir> [--kit <dir>] [--changed <shot>=<shot>]
    uv run dev/rehearsal/mod-check.py restore

A scene is a Rehearsal command file that ends with `quit` (dev/rehearsal/scenarios/).
A kit holds one folder per pair, <kit>/<loader>-<mc>/, each part optional:

    mods/*.jar            the other mod and what it needs (dev/rehearsal/fetch-mods.py)
    config/               their config, for the screens a mod opens at its first launch
    shaderpacks/          for a scene with Iris (scenarios/shader-pack.cmd)
    versions.properties   versions for this run only: neoforge_version, fabric_version,
                          fabric_loader_version, forge_version

`run` takes the pairs one at a time and waits while another game runs on the PC. A dev
client starts from the options of dev/, an empty config and a copy of a world, in the
checkout's own run dir; what was there is set aside and put back at the end, after a
failure too. After a run that was killed, `restore` puts it back. Two failures in a row
stop the series. Results: runs/mod-check/out/<scene>/<loader>-<mc>/ (or --out), emptied
first. To compare two builds, run it in the worktree of each.
"""
import argparse
import sys
import time
from pathlib import Path

from modcheck import launch
from modcheck.aside import Aside, remove
from modcheck.pair import Kit, Pair
from modcheck.report import EVIDENCE, Report, changed_share, write_sheet

ROOT = Path(__file__).resolve().parents[2]
BACKUP = ROOT / 'runs/mod-check/backup'


def main():
    arguments = parser().parse_args()
    sys.stdout.reconfigure(encoding='utf-8', errors='replace', line_buffering=True)
    sys.exit(arguments.action(arguments))


def parser():
    top = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    actions = top.add_subparsers(required=True)

    run = actions.add_parser('run', help='launch the pairs, then report')
    run.set_defaults(action=run_pairs)
    run.add_argument('scene', type=Path)
    run.add_argument('pairs', nargs='+', type=Pair.parse, metavar='loader:mc')
    run.add_argument('--out', type=Path)
    world = run.add_mutually_exclusive_group()
    world.add_argument('--world', help='a save of the run dir by its name, or the path of a world (default: the test '
                                       'world of dev/); a copy is played')
    world.add_argument('--new-world', metavar='SEED')
    mode = run.add_mutually_exclusive_group()
    mode.add_argument('--server', action='store_true', help='a dev server and a client that joins it (Fabric, Forge)')
    mode.add_argument('--production', action='store_true',
                      help='forge:1.20.1 as players have it, the jar of output/ (FARFIELD_JAVA: a Java 17)')
    run.add_argument('--option', action='append', default=[], metavar='KEY:VALUE', help='a line of options.txt')
    run.add_argument('--setting', action='append', default=[], metavar='KEY=VALUE',
                     help='a line of farfield-client.properties')
    run.add_argument('--server-property', action='append', default=[], metavar='KEY=VALUE')
    run.add_argument('--keep-world', action='store_true', help='copy the played world to <out>/<pair>/world')
    run.add_argument('--timeout', type=int, default=600, help='seconds for one scene, the start included')

    report = actions.add_parser('report', help='read the results of a run again')
    report.set_defaults(action=report_again)
    report.add_argument('out', type=Path)
    for command in (run, report):
        command.add_argument('--kit', type=Path)
        command.add_argument('--grep', default=EVIDENCE, help='the log lines to show (a regular expression)')
        command.add_argument('--changed', action='append', default=[], metavar='SHOT=SHOT',
                             help='the share of pixels that differ between two captures of a run')

    restore = actions.add_parser('restore', help='put back the run dirs of a run that was killed')
    restore.set_defaults(action=restore_all)
    return top


def run_pairs(arguments):
    play = (launch.production_client if arguments.production
            else launch.dev_server_and_client if arguments.server else launch.dev_client)
    out = (arguments.out or ROOT / 'runs/mod-check/out' / arguments.scene.stem).absolute()
    # Every pair is checked before the first launch: a series runs unattended.
    try:
        runs = [make_run(arguments, pair, out / pair.name) for pair in arguments.pairs]
        for run in runs:
            launch.check(run, play)
        held = launch.lock()
    except (OSError, ValueError, launch.RunFailed) as error:
        sys.exit(str(error))
    if BACKUP.exists():
        sys.exit(f'an earlier run left its backup in {BACKUP}: `mod-check.py restore` puts it back')
    with held:
        failures, played = play_all(runs, play)
    unclean = print_reports(arguments, out, played) if played else 1
    return 1 if failures else unclean


def play_all(runs, play):
    """How many runs failed, and the results of those that started: a later pair may hold older ones."""
    failures, in_a_row, played = 0, 0, []
    for run in runs:
        try:
            launch.wait_until_free(ROOT)
            if run.out.exists():
                remove(run.out)
            run.out.mkdir(parents=True)
            played.append(run.out)
            print(f'== {run.pair.name}, start {time.strftime("%H:%M:%S")}')
            play(run)
            in_a_row = 0
        except (launch.RunFailed, OSError) as error:
            print(f'{run.pair.name} failed: {error}')
            failures += 1
            in_a_row += 1
        print(f'== {run.pair.name}, end {time.strftime("%H:%M:%S")}')
        if in_a_row == 2:
            print('two failures in a row point at the setup, not at a pair: stopped')
            break
    return failures, played


def make_run(arguments, pair, out):
    return launch.Run(ROOT, pair, arguments.scene.resolve(strict=True), out, Kit(arguments.kit, pair),
                      world=arguments.world, seed=arguments.new_world, options=key_values(arguments.option, ':'),
                      settings=key_values(arguments.setting, '='),
                      server_properties=key_values(arguments.server_property, '='),
                      timeout=arguments.timeout, keep_world=arguments.keep_world)


def report_again(arguments):
    return print_reports(arguments, arguments.out, sorted(f for f in arguments.out.iterdir() if f.is_dir()))


def key_values(texts, separator):
    for text in texts:
        if separator not in text:
            sys.exit(f'{text!r} has no {separator!r}')
    return dict(text.split(separator, 1) for text in texts)


def print_reports(arguments, out, folders):
    unclean = 0
    for folder in folders:
        loader, _, mc = folder.name.partition('-')
        mod_ids = Kit(arguments.kit, Pair(loader, mc)).mod_ids(loader) if arguments.kit else {}
        report = Report(folder, mod_ids, arguments.grep)
        print(report.text())
        unclean += bool(report.problems)
        for first, second in key_values(arguments.changed, '=').items():
            shots = folder / f'{first}.png', folder / f'{second}.png'
            if all(shot.exists() for shot in shots):
                print(f'  {first} against {second}: {changed_share(*shots):.2%} of the pixels differ')
            else:
                print(f'  {first} against {second}: a capture is missing')
                unclean += 1
    sheet = write_sheet(folders, out / 'sheet.png')
    print(f'captures: {sheet}' if sheet else 'no captures')
    return 1 if unclean else 0


def restore_all(_arguments):
    try:
        held = launch.lock()
    except launch.RunFailed as error:
        sys.exit(str(error))
    with held:
        if not BACKUP.exists():
            print('nothing to put back')
            return 0
        if games := launch.running_games(ROOT):
            sys.exit(f'a game still runs:\n{games}')
        launch.put_back(Aside.load(BACKUP))
    return 0


if __name__ == '__main__':
    main()
