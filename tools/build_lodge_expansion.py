"""Build four new vanilla Lodge rooms as a standalone Minecraft datapack."""
import json
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile, ZIP_DEFLATED

from build_lodge_rooms import ROOT, Room, write_nbt

NAMESPACE = 'adventurers_lodge_expansion'


class ExpansionRoom(Room):
    def archive(self):
        self.rug(2, 2, 5, 5, 'blue', 'light_blue')
        self.rug(10, 10, 13, 13, 'blue', 'light_blue')
        for x1, x2 in ((2, 5), (10, 13)):
            self.fill(x1, 1, 1, x2, 3, 1, 'bookshelf')
            self.fill(x1, 1, 14, x2, 3, 14, 'bookshelf')
        self.table(3, 4, 5, 4)
        self.chair(4, 5, 'north')
        self.put(4, 2, 4, 'flower_pot')
        self.put(11, 1, 3, 'lectern', facing='south', has_book=False, powered=False)
        self.chair(12, 12, 'north')
        self.table(10, 11, 11, 11)
        self.lantern(10, 2, 11)
        self.hall_banner(4, 'blue')

    def kitchen(self):
        self.hearth()
        self.rug(2, 2, 5, 5, 'green', 'white')
        self.table(3, 3, 5, 4)
        for x in (3, 4, 5):
            self.chair(x, 2, 'south')
            self.chair(x, 5, 'north')
        self.fill(10, 0, 10, 14, 0, 14, 'polished_andesite')
        self.fill(10, 1, 14, 14, 1, 14, 'dark_oak_planks')
        self.put(11, 1, 14, 'smoker', facing='north', lit=False)
        self.put(13, 1, 14, 'furnace', facing='north', lit=False)
        self.put(14, 1, 12, 'cauldron')
        for x in (2, 3, 4, 5):
            self.barrel(x, 1, 14, facing='north')
            self.barrel(x, 2, 14, facing='north')
        self.slab(3, 1, 12)
        self.plant(3, 12, 'dandelion')
        self.hall_banner(4, 'green')

    def conservatory(self):
        for x, z, flower in ((2, 2, 'azalea_bush'), (10, 2, 'flowering_azalea_bush'),
                             (2, 10, 'birch_sapling'), (10, 10, 'cornflower')):
            self.fill(x, 0, z, x + 3, 0, z + 3, 'moss_block')
            self.fill(x, 1, z, x + 3, 1, z, 'mossy_stone_bricks')
            self.fill(x, 1, z + 3, x + 3, 1, z + 3, 'mossy_stone_bricks')
            self.fill(x, 1, z + 1, x, 1, z + 2, 'mossy_stone_bricks')
            self.fill(x + 3, 1, z + 1, x + 3, 1, z + 2, 'mossy_stone_bricks')
            self.fill(x + 1, 1, z + 1, x + 2, 1, z + 2, 'moss_block')
            self.plant(x + 1, z + 1, flower)
            self.plant(x + 2, z + 2)
        for x in (3, 4, 11, 12):
            for z in (0, 15):
                self.fill(x, 3, z, x, 4, z, 'green_stained_glass')
        self.hall_banner(4, 'lime')

    def cartography(self):
        self.rug(2, 2, 5, 5, 'brown', 'yellow')
        self.table(3, 3, 5, 4)
        self.chair(4, 5, 'north')
        self.put(4, 2, 4, 'flower_pot')
        self.fill(10, 1, 14, 14, 1, 14, 'dark_oak_planks')
        self.put(12, 1, 14, 'cartography_table')
        self.lantern(13, 2, 14)
        for x in (2, 4):
            self.barrel(x, 1, 14, facing='north')
            self.barrel(x, 2, 14, facing='north')
        self.double_chest(10, 1, 3)
        self.put(4, 1, 12, 'lectern', facing='north', has_book=False, powered=False)
        self.hall_banner(11, 'yellow')

    def hall_banner(self, x, color):
        self.put(x, 4, 1, f'{color}_wall_banner', facing='south')


ROOMS = {
    'archive': ('Lodge Archive', 'bookshelf', 'Blue rugs, tall shelves and a reading desk.'),
    'kitchen': ('Lodge Pantry Kitchen', 'smoker', 'Grated hearth, dining table, smoker and barrel pantry.'),
    'conservatory': ('Lodge Conservatory', 'moss_block', 'Four moss planters, potted plants and green glass.'),
    'cartography': ('Lodge Map Room', 'cartography_table', 'Mapmaking bench, planning table and expedition storage.'),
}


def main():
    archive = ROOT / 'examples/room-packs/adventurers-lodge-expansion.zip'
    with TemporaryDirectory() as scratch, ZipFile(archive, 'w', ZIP_DEFLATED) as pack:
        pack.writestr('pack.mcmeta', json.dumps({
            'pack': {'pack_format': 48, 'description': "Adventurer's Lodge Expansion"},
        }, indent=2))
        for name, (title, icon, description) in ROOMS.items():
            room = ExpansionRoom(name)
            room.architecture()
            getattr(room, name)()
            nbt = Path(scratch) / f'{name}.nbt'
            write_nbt(nbt, room.structure_nbt())
            pack.writestr(f'data/{NAMESPACE}/structure/rooms/{name}.nbt', nbt.read_bytes())
            pack.writestr(f'data/{NAMESPACE}/adventurersbag/rooms/{name}.json', json.dumps({
                'name': title,
                'structure': f'{NAMESPACE}:rooms/{name}',
                'icon': f'minecraft:{icon}',
                'price': {'item': 'minecraft:emerald', 'count': 10},
                'role': 'ordinary',
                'starter': True,
                'floor_layer': 0,
                'description': description,
            }, indent=2))
    print(archive)


if __name__ == '__main__':
    main()
