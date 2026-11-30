"""Build the Lodge ME Vault pack for the matching Adventurer's Bag mod build."""
import json
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZipFile

from build_lodge_rooms import ROOT, Room
from inspect_room_nbt import write_nbt

NAMESPACE = 'adventurers_lodge_me'
NAME = 'me_vault'


class MeVault(Room):
    def device(self, x, y, z, block, **properties):
        self.blocks[x, y, z] = (block, tuple(sorted(properties.items())))

    def cable(self, x, z, terminal=False):
        self.device(x, 1, z, 'ae2:cable_bus', waterlogged='false', light_level='0')
        if terminal:
            self.terminal_pos = (x, 1, z)

    def build(self):
        self.architecture()

        # Backplane behind the storage rack. The terminal occupies the free
        # south face of its cable, looking onto the service aisle.
        self.device(2, 1, 2, 'ae2:controller')
        self.device(2, 1, 1, 'ae2:energy_acceptor')
        self.device(1, 1, 2, 'ae2:energy_cell')
        for x in (3, 4, 5):
            self.cable(x, 2, terminal=x == 3)
        self.device(4, 1, 1, 'ae2:spatial_anchor', facing='up', powered='false')
        self.device(5, 1, 1, 'ae2:interface')
        self.device(2, 1, 3, 'ae2:drive', facing='south', spin='0')
        self.device(4, 1, 3, 'ae2:drive', facing='south', spin='0')
        self.device(5, 1, 3, 'extendedae:ex_drive', facing='south', spin='0')

        self.fill(2, 0, 1, 5, 0, 4, 'polished_deepslate')
        self.rug(10, 2, 13, 5, 'cyan', 'light_blue')
        self.rug(2, 10, 5, 13, 'cyan', 'light_blue')
        self.table(10, 3, 12, 4)
        self.chair(11, 5, 'north')
        self.put(11, 2, 4, 'flower_pot')
        self.fill(2, 1, 14, 5, 2, 14, 'bookshelf')
        for x in (10, 12, 14):
            self.barrel(x, 1, 14, facing='north')
        self.put(11, 4, 1, 'cyan_wall_banner', facing='south')

        root = self.structure_nbt()
        palette = root[2]['palette'][1][1]
        for entry in root[2]['blocks'][1][1]:
            block = palette[entry['state'][1]]['Name'][1]
            if block == 'ae2:cable_bus':
                nbt = {
                    'id': (8, block),
                    'cable': (10, {'id': (8, 'ae2:fluix_glass_cable')}),
                }
                if tuple(entry['pos'][1][1]) == self.terminal_pos:
                    nbt['south'] = (10, {'id': (8, 'ae2:crafting_terminal')})
                entry['nbt'] = (10, nbt)
        return root


def main():
    archive = ROOT / 'examples/room-packs/adventurers-lodge-me.zip'
    with TemporaryDirectory() as scratch, ZipFile(archive, 'w', ZIP_DEFLATED) as pack:
        pack.writestr('pack.mcmeta', json.dumps({
            'pack': {'pack_format': 48, 'description': "Adventurer's Lodge ME Vault"},
        }))
        nbt = Path(scratch) / f'{NAME}.nbt'
        write_nbt(nbt, MeVault(NAME).build())
        pack.writestr(f'data/{NAMESPACE}/structure/rooms/{NAME}.nbt', nbt.read_bytes())
        pack.writestr(f'data/{NAMESPACE}/adventurersbag/rooms/{NAME}.json', json.dumps({
            'name': 'Lodge ME Vault',
            'structure': f'{NAMESPACE}:rooms/{NAME}',
            'icon': 'ae2:drive',
            'description': 'AE2 storage with a crafting terminal, powered chunk loader and specialty cells.',
            'price': {'item': 'ae2:cell_component_256k', 'count': 1},
            'role': 'ae2',
            'starter': True,
            'floor_layer': 0,
            'required_mods': ['appmek', 'appflux', 'megacells', 'enderdrives', 'extendedae'],
        }, indent=2))
    print(archive)


if __name__ == '__main__':
    main()
