"""Build the Lodge utility rooms and the late-game ore processing room pack."""
import json
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZipFile

from build_lodge_rooms import ROOT, Room, i_list
from inspect_room_nbt import read_nbt, write_nbt

NAMESPACE = 'adventurers_lodge_utility'
MEKANISM_SOURCE = ROOT / 'src/main/resources/data/adventurersbag/structure/rooms/full/mekanism_ore_processing.nbt'


class UtilityRoom(Room):
    def cold_pantry(self):
        for x1, z1 in ((2, 2), (10, 2), (2, 10), (10, 10)):
            self.fill(x1, 0, z1, x1 + 3, 0, z1 + 3, 'packed_ice')
            self.rug(x1, z1, x1 + 3, z1 + 3, 'light_blue', 'white')
        for x in (2, 3, 4, 5, 10, 11, 12, 13):
            for z in (0, 15):
                self.fill(x, 2, z, x, 4, z, 'packed_ice')
        self.double_chest(2, 1, 2)
        self.double_chest(11, 1, 2)
        for x in (2, 3, 4, 5, 10, 11, 12, 13):
            self.barrel(x, 1, 14, facing='north')
            self.barrel(x, 2, 14, facing='north')
        for x, z in ((3, 3), (12, 3), (3, 12), (12, 12)):
            self.put(x, 4, z, 'soul_lantern', hanging=True, waterlogged=False)
        self.table(10, 11, 12, 11)
        self.put(11, 4, 1, 'light_blue_wall_banner', facing='south')

    def library(self):
        # Leave one gap in the 16-shelf ring for access. Keep the inner ring clear.
        self.put(3, 1, 3, 'enchanting_table')
        for x in range(1, 6):
            for z in range(1, 6):
                if max(abs(x - 3), abs(z - 3)) == 2 and (x, z) != (5, 3):
                    self.put(x, 1, z, 'bookshelf')
        for x1, x2 in ((2, 5), (10, 13)):
            self.fill(x1, 1, 14, x2, 3, 14, 'bookshelf')
        self.rug(10, 2, 13, 5, 'purple', 'magenta')
        self.rug(2, 10, 5, 13, 'purple', 'magenta')
        self.table(10, 3, 12, 4)
        self.chair(11, 5, 'north')
        self.put(11, 2, 4, 'flower_pot')
        self.put(4, 1, 12, 'lectern', facing='north', has_book=False, powered=False)
        self.put(11, 4, 1, 'purple_wall_banner', facing='south')

    def farm(self):
        beds = ((2, 2, 3, 3, 'wheat'), (10, 2, 12, 3, 'carrots'),
                (2, 10, 3, 12, 'potatoes'), (10, 10, 12, 12, 'beetroots'))
        for x1, z1, water_x, water_z, crop in beds:
            self.fill(x1, 0, z1, x1 + 3, 0, z1 + 3, 'farmland', moisture=7)
            self.fill(x1, 1, z1, x1 + 3, 1, z1 + 3, crop, age=0)
            self.put(water_x, 0, water_z, 'water', level=0)
            self.put(water_x, 1, water_z, 'air')
            self.put(water_x, 4, water_z, 'chain', axis='y', waterlogged=False)
            self.lantern(water_x, 3, water_z, hanging=True)
            self.fill(x1, 7, z1, x1 + 3, 7, z1 + 3, 'glass')
        for x in (2, 5, 10, 13):
            self.barrel(x, 1, 14, facing='north')
        self.put(4, 4, 1, 'green_wall_banner', facing='south')


def oreworks():
    """Build the standard Lodge shell and raise the service deck above its roof."""
    source, _ = read_nbt(MEKANISM_SOURCE)
    data = source[2]
    palette = data['palette'][1][1]
    original = {tuple(entry['pos'][1][1]): entry for entry in data['blocks'][1][1]}

    def block_name(entry):
        return palette[entry['state'][1]]['Name'][1]

    retained = {}
    for (x, y, z), entry in original.items():
        name = block_name(entry)
        if not (name.startswith(('mekanism:', 'mekanismgenerators:'))
                or name in ('minecraft:barrel', 'minecraft:hopper',
                            'minecraft:water', 'minecraft:spruce_trapdoor')):
            continue
        # The tower stack, its top-mounted solar equipment, and everything
        # below the deck keep their original elevations.
        on_deck = 6 <= y <= 10 and 'thermal_evaporation' not in name
        pos = (x, y + 2 if on_deck else y, z)
        if pos in retained:
            raise ValueError(f'Raised Oreworks deck overlaps equipment at {pos}')
        retained[pos] = entry

    for (x, y, z), entry in original.items():
        if y != 5 or not block_name(entry).endswith(('_cable', '_pipe', '_tube')):
            continue
        above = original.get((x, 6, z))
        if above is not None and block_name(above) == block_name(entry):
            # Extend each live vertical crossing through the taller ceiling.
            for height in (6, 7):
                pos = (x, height, z)
                if pos in retained:
                    raise ValueError(f'Oreworks riser overlaps equipment at {pos}')
                retained[pos] = entry

    shell = Room('oreworks')
    shell.architecture()
    # Drop a light fixture as a unit when its chain, bracket or lamp would
    # intersect equipment. Keep the ceiling and the four arches.
    for (x, y, z), (name, _) in tuple(shell.blocks.items()):
        if name != 'minecraft:lantern':
            continue
        fixture = [(x, y + offset, z) for offset in range(3)]
        if any(pos in retained for pos in fixture):
            for pos in fixture:
                shell.blocks.pop(pos, None)
    # Leave the inside of the evaporation column open all the way up.
    for x in (10, 11):
        for z in (10, 11):
            for y in range(1, 8):
                shell.blocks.pop((x, y, z), None)

    root = shell.structure_nbt()
    result = root[2]
    result['size'] = data['size']
    states = result['palette'][1][1]
    blocks = {tuple(entry['pos'][1][1]): entry for entry in result['blocks'][1][1]}
    settings = ('component_config', 'connection', 'mode', 'sorting', 'eject', 'pull',
                'dumping', 'dump_left', 'dump_right', 'control_type')
    for pos, original_entry in retained.items():
        state = palette[original_entry['state'][1]]
        if state not in states:
            states.append(state)
        entry = {'pos': i_list(pos), 'state': (3, states.index(state))}
        if 'nbt' in original_entry:
            nbt = original_entry['nbt'][1]
            name = block_name(original_entry)
            keys = ('id', 'main', *settings) if name.startswith(('mekanism:', 'mekanismgenerators:')) else ('id',)
            entry['nbt'] = (10, {key: nbt[key] for key in keys if key in nbt})
        blocks[pos] = entry
    result['blocks'] = (9, (10, list(blocks.values())))
    return root


VANILLA_ROOMS = {
    'cold_pantry': ('Lodge Ice Pantry', 'packed_ice', 'Packed ice, soul lanterns and empty food storage.'),
    'library': ('Lodge Enchanting Library', 'enchanting_table', 'Fifteen enchanting shelves and a reading alcove.'),
    'farm': ('Lodge Four-Crop Farm', 'wheat', 'Sixty irrigated crop spaces, glass skylights and harvest barrels.'),
}


def add_room(pack, scratch, name, title, icon, description, root, *, starter=True,
             price_item='minecraft:emerald', price_count=10, required_mods=()):
    nbt = Path(scratch) / f'{name}.nbt'
    write_nbt(nbt, root)
    pack.writestr(f'data/{NAMESPACE}/structure/rooms/{name}.nbt', nbt.read_bytes())
    pack.writestr(f'data/{NAMESPACE}/adventurersbag/rooms/{name}.json', json.dumps({
        'name': title,
        'structure': f'{NAMESPACE}:rooms/{name}',
        'icon': icon,
        'description': description,
        'price': {'item': price_item, 'count': price_count},
        'role': 'ordinary',
        'starter': starter,
        'floor_layer': 0,
        'required_mods': list(required_mods),
    }, indent=2))


def main():
    archive = ROOT / 'examples/room-packs/adventurers-lodge-utility.zip'
    with TemporaryDirectory() as scratch, ZipFile(archive, 'w', ZIP_DEFLATED) as pack:
        pack.writestr('pack.mcmeta', json.dumps({
            'pack': {'pack_format': 48, 'description': "Adventurer's Lodge Utility Rooms"},
        }))
        for name, (title, icon, description) in VANILLA_ROOMS.items():
            room = UtilityRoom(name)
            room.architecture()
            getattr(room, name)()
            add_room(pack, scratch, name, title, f'minecraft:{icon}', description, room.structure_nbt())
        add_room(pack, scratch, 'oreworks', 'Lodge Mekanism Oreworks', 'mekanism:chemical_crystallizer',
                 'Late-game slurry processing, ultimate factories and utility equipment.',
                 oreworks(), price_item='mekanism:digital_miner', price_count=1,
                 required_mods=('mekanism', 'mekanismgenerators'))
    print(archive)


if __name__ == '__main__':
    main()
