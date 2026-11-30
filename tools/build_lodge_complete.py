"""Combine all Lodge room releases into a single replacement datapack."""
import json
from zipfile import ZIP_DEFLATED, ZipFile

from build_lodge_rooms import ROOT

PACKS = ROOT / 'examples/room-packs'
SOURCES = (
    'adventurers-lodge.zip',
    'adventurers-lodge-expansion.zip',
    'adventurers-lodge-utility.zip',
    'adventurers-lodge-me.zip',
    'adventurers-lodge-builtin-replacement.zip',
)
REPLACE_BUILTINS = 'data/adventurersbag/room_catalog/replace_builtins.json'


def main():
    contents = {}
    for source in SOURCES:
        with ZipFile(PACKS / source) as pack:
            for entry in pack.infolist():
                if entry.is_dir() or not entry.filename.startswith('data/'):
                    continue
                if entry.filename in contents:
                    raise ValueError(f'Duplicate Lodge resource: {entry.filename}')
                contents[entry.filename] = pack.read(entry)
    archive = PACKS / 'adventurers-lodge-complete.zip'
    with ZipFile(archive, 'w', ZIP_DEFLATED) as pack:
        pack.writestr('pack.mcmeta', json.dumps({
            'pack': {'pack_format': 48, 'description': "Adventurer's Lodge Complete Room Catalog"},
        }, indent=2))
        pack.writestr(REPLACE_BUILTINS, '{}\n')
        for path, data in sorted(contents.items()):
            pack.writestr(path, data)
    print(archive)


if __name__ == '__main__':
    main()
