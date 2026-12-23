"""Reads what a run left (latest.log, outbox.jsonl, *.png) and says whether it proves anything."""
import json
import re
from collections import Counter
from pathlib import Path

ERROR = re.compile(r'/(ERROR|FATAL)\]')
MIXIN_FAILURE = re.compile(r'Mixin apply failed|InvalidInjectionException|InjectionError|MixinApplyError')
CRASH = re.compile(r'Crash report saved to|---- Minecraft Crash Report ----')
LINE_HEAD = re.compile(r'^(\[[^\]]*\] *)+')
NUMBER = re.compile(r'-?\d+')
RENDERER = re.compile(r'LOD renderer: .*drawn.*')
EVIDENCE = r'Terrain fog'
KEPT_LINES = 12


class Report:
    def __init__(self, folder, mod_ids=None, grep=EVIDENCE):
        self.folder = Path(folder)
        log = self.folder / 'latest.log'
        self.has_log = log.exists()
        lines = log.read_text('utf-8', 'replace').splitlines() if self.has_log else []
        server = self.folder / 'server.log'
        both = lines + server.read_text('utf-8', 'replace').splitlines() if server.exists() else lines
        outbox = self.folder / 'outbox.jsonl'
        self.replies = parse_outbox(outbox.read_text('utf-8', 'replace')) if outbox.exists() else []
        # Forge 47 lists the mods in its debug log; a production client has none, and names the jars.
        debug = self.folder / 'debug.log'
        listed = lines + debug.read_text('utf-8', 'replace').splitlines() if debug.exists() else lines
        self.missing_mods = [mod for mod, jar in (mod_ids or {}).items()
                             if not names_mod(listed, mod) and not any(f'Found mod file {jar} ' in line for line in lines)]
        self.mod_ids = list(mod_ids or {})
        # The same error at other coordinates is one error.
        self.errors = Counter(NUMBER.sub('N', LINE_HEAD.sub('', line))[:170] for line in both if ERROR.search(line))
        self.farfield_errors = sum(1 for line in both if ERROR.search(line) and 'farfield' in line.lower())
        self.mixin_failures = sum(1 for line in both if MIXIN_FAILURE.search(line))
        self.crashed = any(CRASH.search(line) for line in both)
        self.states = [sections_drawn(reply) for reply in self.replies if reply['cmd'] == 'state']
        self.renderer = [match.group()[:230] for match in map(RENDERER.search, lines) if match]
        found = re.compile(grep)
        self.evidence = Counter(line[found.search(line).start():][:300] for line in lines if found.search(line))

    @property
    def failed_commands(self):
        """`wait stable` left out: it often times out with nothing left to draw (R-37); see `unsettled`."""
        return [reply['cmd'] for reply in self.replies if not reply['ok'] and not reply['cmd'].startswith('wait stable')]

    @property
    def unsettled(self):
        return sum(1 for reply in self.replies if not reply['ok'] and reply['cmd'].startswith('wait stable'))

    @property
    def drawn(self):
        """LOD sections drawn at each screenshot, from the `state` before it."""
        by_shot, last = {}, None
        for reply in self.replies:
            verb = reply['cmd'].split()[0]
            if verb == 'state':
                last = sections_drawn(reply)
            elif verb == 'screenshot':
                by_shot[reply['cmd'].split()[1]] = last
                last = None
        return by_shot

    @property
    def problems(self):
        found = []
        if not self.has_log:
            return ['no game log']
        if self.crashed:
            found.append('the game crashed')
        if not any(reply['cmd'] == 'quit' for reply in self.replies):
            found.append('the scene did not reach its end')
        if not any(self.states):
            found.append('no `state` of the scene saw an LOD drawn')
        if self.missing_mods:
            found.append('not named in the log: ' + ', '.join(self.missing_mods))
        if self.mixin_failures:
            found.append(f'{self.mixin_failures} mixin failure lines')
        if self.failed_commands:
            found.append('failed commands: ' + '; '.join(self.failed_commands))
        return found

    def text(self):
        lines = [f'## {self.folder.name}: {"; ".join(self.problems) or "clean"}']
        if self.mod_ids:
            lines.append('  mods: ' + ', '.join(self.mod_ids))
        if self.drawn:
            lines.append('  sections drawn: ' + ', '.join(f'{shot} {n}' for shot, n in self.drawn.items()))
        if self.unsettled:
            lines.append(f'  wait stable timed out {self.unsettled} times')
        lines += [f'  {n}x {line}' for line, n in list(self.evidence.items())[:KEPT_LINES]]
        if len(self.evidence) > KEPT_LINES:
            lines.append(f'  and {len(self.evidence) - KEPT_LINES} more such lines')
        if self.renderer:
            lines.append(f'  last of {len(self.renderer)}: {self.renderer[-1]}')
        lines.append(f'  error lines: {sum(self.errors.values())}, of them naming Farfield: {self.farfield_errors}')
        lines += [f'    {n}x {line}' for line, n in self.errors.most_common(4)]
        return '\n'.join(lines)


def parse_outbox(text):
    replies = []
    for line in text.splitlines():
        try:
            replies.append(json.loads(line))
        except json.JSONDecodeError:
            # A killed game leaves its last reply half written.
            print(f'outbox: unreadable line left out: {line[:80]}')
    return replies


def sections_drawn(state):
    # With the LODs off, `drawn` keeps the count of the last frame that had them.
    lod = state.get('lod', {})
    return lod.get('drawn', 0) if lod.get('drawing') else 0


def names_mod(lines, mod_id):
    word = re.compile(rf'(?<![\w-]){re.escape(mod_id)}(?![\w-])')
    return any(word.search(line) for line in lines)


def write_sheet(folders, target, width=427):
    """One row per run, one column per shot name, in the order the shots were taken."""
    from PIL import Image, ImageDraw
    rows = {folder.name: {p.stem: p for p in sorted(folder.glob('*.png'), key=lambda p: p.stat().st_mtime)}
            for folder in map(Path, folders)}
    names = list(dict.fromkeys(name for shots in rows.values() for name in shots))
    if not names:
        return None
    height, label = width * 9 // 16, 14
    sheet = Image.new('RGB', (width * len(names), (height + label) * len(rows)))
    draw = ImageDraw.Draw(sheet)
    for row, (run, shots) in enumerate(rows.items()):
        for column, name in enumerate(names):
            x, y = column * width, row * (height + label)
            draw.text((x + 4, y), f'{run} {name}', fill='white')
            if name in shots:
                with Image.open(shots[name]) as image:
                    sheet.paste(image.convert('RGB').resize((width, height)), (x, y + label))
    sheet.save(target)
    return target


def changed_share(first, second, threshold=8):
    """The share of pixels whose gray level differs by more than the threshold, 0 to 1."""
    from PIL import Image, ImageChops
    with Image.open(first) as a, Image.open(second) as b:
        if a.size != b.size:
            raise ValueError(f'{first} is {a.size}, {second} is {b.size}')
        histogram = ImageChops.difference(a.convert('RGB'), b.convert('RGB')).convert('L').histogram()
    return sum(histogram[threshold + 1:]) / sum(histogram)
