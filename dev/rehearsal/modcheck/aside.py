"""Sets files and folders of a run dir aside for a run, and puts them back after it.

Each one is renamed into a backup folder, never copied or edited in place, and a
manifest is written before the first rename. A run killed halfway therefore loses
nothing: `restore` reads the manifest, whatever step the run had reached.
"""
import errno
import json
import os
import shutil
import stat
import time
from pathlib import Path

MANIFEST = 'manifest.json'


class Aside:
    def __init__(self, backup, retry_seconds=30):
        self.backup = Path(backup)
        self.retry_seconds = retry_seconds
        self.entries = []

    def start(self):
        if self.backup.exists():
            raise FileExistsError(f'an earlier run left its backup in {self.backup}: `mod-check.py restore` puts it back')
        self.backup.mkdir(parents=True)
        self._write()

    def take(self, live):
        """Moves `live` out of the way, there or not; what the run puts in its place goes at the restore."""
        live = Path(live).absolute()
        entry = {'live': str(live), 'existed': live.exists(), 'stored': f'{len(self.entries)}-{live.name}'}
        self.entries.append(entry)
        self._write()
        if entry['existed']:
            self._retry(lambda: live.rename(self.backup / entry['stored']))

    def restore(self):
        for entry in self.entries:
            live, stored = Path(entry['live']), self.backup / entry['stored']
            if stored.exists():
                self._retry(lambda live=live: remove(live))
                self._retry(lambda live=live, stored=stored: stored.rename(live))
            elif not entry['existed']:
                self._retry(lambda live=live: remove(live))
            # Otherwise the rename never happened, or an earlier restore already did this one.
        shutil.rmtree(self.backup)

    @classmethod
    def load(cls, backup, retry_seconds=30):
        aside = cls(backup, retry_seconds)
        manifest = aside.backup / MANIFEST
        # Without a manifest the run stopped before it moved anything.
        aside.entries = json.loads(manifest.read_text('utf-8')) if manifest.exists() else []
        return aside

    def _write(self):
        fresh = self.backup / (MANIFEST + '.new')
        fresh.write_text(json.dumps(self.entries, indent=1), 'utf-8')
        os.replace(fresh, self.backup / MANIFEST)

    def _retry(self, action):
        # Windows refuses to move or delete a file the closing game still holds.
        deadline = time.monotonic() + self.retry_seconds
        while True:
            try:
                return action()
            except OSError as error:
                if error.errno not in (errno.EACCES, errno.EPERM, errno.ENOTEMPTY) or time.monotonic() >= deadline:
                    raise
                time.sleep(0.5)


def remove(path):
    if path.is_dir():
        shutil.rmtree(path, onexc=_writable_then_again)
    else:
        path.unlink(missing_ok=True)


def _writable_then_again(function, path, _error):
    os.chmod(path, stat.S_IWRITE)
    function(path)
