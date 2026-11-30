"""Build the four vanilla lodge rooms as a reproducible, independent room datapack.
Concepts and authored layouts: design/rooms/adventurers-lodge/.
"""
from pathlib import Path
import json, sys, zipfile, hashlib
sys.path.insert(0, str(Path(__file__).resolve().parent))
from inspect_room_nbt import write_nbt

ROOT = Path(__file__).resolve().parents[1]
PACK = ROOT / 'examples/room-packs/adventurers-lodge'
DESIGN = ROOT / 'design/rooms/adventurers-lodge'
NAMESPACE = 'adventurers_lodge'
SIZE = (16, 8, 16)
ROOMS = {
    'bedroom': ('Wayfarer\u2019s Bedchamber', 'bedroom', 'red_bed', 10),
    'treasure': ('Guild Treasury', 'treasure', 'chest', 10),
    'workshop': ('Artisan\u2019s Workshop', 'workshop', 'crafting_table', 10),
    'base': ('Hearth Hall', 'base', 'lantern', 5),
}

def i_list(values): return (9, (3, list(values)))
def d_list(values): return (9, (6, list(values)))

class Room:
    def __init__(self, name):
        self.name = name
        self.blocks = {}
        self.entities = []
    def put(self, x,y,z, block, **properties):
        assert 0 <= x < 16 and 0 <= y < 8 and 0 <= z < 16, (x,y,z)
        self.blocks[(x,y,z)] = ('minecraft:'+block, tuple(sorted((k,str(v).lower()) for k,v in properties.items())))
    def fill(self, x1,y1,z1,x2,y2,z2,block,**props):
        for x in range(x1,x2+1):
            for y in range(y1,y2+1):
                for z in range(z1,z2+1): self.put(x,y,z,block,**props)
    def stairs(self,x,y,z,wood='spruce',facing='north',half='bottom'):
        self.put(x,y,z,wood+'_stairs',facing=facing,half=half,shape='straight',waterlogged=False)
    def slab(self,x,y,z,material='dark_oak',kind='top'):
        self.put(x,y,z,material+'_slab',type=kind,waterlogged=False)
    def barrel(self,x,y,z,facing='south'):
        self.put(x,y,z,'barrel',facing=facing,open=False)
    def chest(self,x,y,z,facing='south',kind='single'):
        self.put(x,y,z,'chest',facing=facing,type=kind,waterlogged=False)
    def double_chest(self,x,y,z):
        self.chest(x,y,z,kind='right');self.chest(x+1,y,z,kind='left')
    def lantern(self,x,y,z,hanging=False):self.put(x,y,z,'lantern',hanging=hanging,waterlogged=False)
    def rug(self,x1,z1,x2,z2,border='red',inside='white'):
        for x in range(x1,x2+1):
            for z in range(z1,z2+1):self.put(x,1,z,(border if x in (x1,x2) or z in (z1,z2) else inside)+'_carpet')
    def chair(self,x,z,facing):self.stairs(x,1,z,facing=facing)
    def table(self,x1,z1,x2,z2):
        for x in range(x1,x2+1):
            for z in range(z1,z2+1):
                if x in (x1,x2):self.stairs(x,1,z,'dark_oak','west' if x==x1 else 'east','top')
                else:self.slab(x,1,z)
    def plant(self,x,z,kind='fern',y=2):self.put(x,y,z,'potted_'+kind)
    def lodge_walls(self, beam_y=6):
        for n in range(16):
            for x,z in ((n,0),(n,15),(0,n),(15,n)):
                self.put(x,0,z,'stone_bricks');self.put(x,1,z,'stone_bricks')
                self.fill(x,2,z,x,beam_y-1,z,'smooth_sandstone')
                self.put(x,beam_y,z,'dark_oak_log',axis='x' if z in (0,15) else 'z')
        for x,z in [(0,0),(0,15),(15,0),(15,15)]+[(x,z) for x in (6,9) for z in (0,15)]+[(x,z) for x in (0,15) for z in (6,9)]:
            self.fill(x,1,z,x,beam_y,z,'stripped_spruce_log',axis='y')
        # Four aligned, two-block-wide passages. Three full blocks of headroom.
        for x in (7,8):
            for z in (0,15):
                self.fill(x,1,z,x,3,z,'air');self.stairs(x,4,z,'dark_oak','east' if x==7 else 'west','top')
        for z in (7,8):
            for x in (0,15):
                self.fill(x,1,z,x,3,z,'air');self.stairs(x,4,z,'dark_oak','south' if z==7 else 'north','top')

    def architecture(self):
        self.fill(0,0,0,15,0,15,'spruce_planks')
        self.lodge_walls()
        # Complete ceiling; concept pictures deliberately cut away this roof.
        self.fill(0,7,0,15,7,15,'spruce_planks')
        for n in (3,12):
            self.fill(n,6,1,n,6,14,'dark_oak_log',axis='z')
            self.fill(1,6,n,14,6,n,'dark_oak_log',axis='x')
        for x,z in ((3,3),(12,3),(3,12),(12,12)):
            self.put(x,5,z,'chain',axis='y',waterlogged=False);self.lantern(x,4,z,True)
        # Architectural wall brackets and lanterns near every doorway.
        for x,z,axis in ((5,1,'z'),(10,1,'z'),(5,14,'z'),(10,14,'z'),(1,5,'x'),(1,10,'x'),(14,5,'x'),(14,10,'x')):
            self.put(x,5,z,'dark_oak_log',axis=axis);self.put(x,4,z,'chain',axis='y',waterlogged=False);self.lantern(x,3,z,True)
    def hearth(self):
        self.fill(10,0,1,14,0,5,'stone_bricks')
        self.fill(11,1,1,13,5,1,'stone_bricks')
        for x in (11,13):self.fill(x,1,2,x,3,3,'stone_bricks')
        self.put(12,1,2,'campfire',facing='south',lit=True,signal_fire=False,waterlogged=False)
        self.fill(12,1,3,12,2,3,'iron_bars',north=False,south=False,east=True,west=True,waterlogged=False)
        for x in range(11,14):self.stairs(x,3,2,'stone_brick','south','bottom')
        self.fill(12,4,2,12,7,2,'stone_bricks')
    def banner(self,x,z):self.put(x,4,z,'red_wall_banner',facing='south')
    def bedroom(self):
        self.rug(2,3,5,5);self.rug(10,3,13,5);self.rug(2,10,5,13);self.rug(10,10,13,13)
        for x in (3,5):
            self.put(x,1,2,'red_bed',facing='north',part='head',occupied=False)
            self.put(x,1,3,'red_bed',facing='north',part='foot',occupied=False)
            self.put(x,1,1,'dark_oak_trapdoor',facing='north',half='bottom',open=True,powered=False,waterlogged=False)
            self.banner(x,1)
        for x in (2,4):self.barrel(x,1,2);self.lantern(x,2,2)
        self.hearth()
        self.fill(2,1,14,5,2,14,'bookshelf')
        self.put(3,1,12,'lectern',facing='north',has_book=False,powered=False)
        self.chair(3,10,'south');self.table(5,11,5,11);self.lantern(5,2,11)
        for x in (11,13):
            for y in (1,2):self.barrel(x,y,14)
        for x in range(11,14):self.stairs(x,1,11,facing='south')
    def treasury(self):
        for x0,z0 in ((1,1),(10,1),(1,10),(10,10)):
            for x in range(x0,x0+5):
                for z in range(z0,z0+5):
                    if x in (x0,x0+4) or z in (z0,z0+4):
                        self.put(x,0,z,'gold_block' if x in (x0,x0+4) and z in (z0,z0+4) else 'polished_blackstone')
        self.rug(2,3,5,5,'white','red');self.rug(10,3,13,5,'white','red')
        self.double_chest(2,1,2);self.double_chest(4,1,2)
        self.table(2,4,5,4)
        for x in (11,13):
            self.chest(x,1,2);self.chest(x,3,2)
        for x in range(11,14):self.slab(x,2,2,'spruce','top')
        for x in (10,14):self.fill(x,1,2,x,4,2,'stripped_spruce_log',axis='y')
        self.barrel(13,1,4)
        self.fill(2,1,14,5,3,14,'dark_oak_planks')
        for x in (3,5):
            self.slab(x,1,12,'polished_andesite','bottom')
            nbt={'id':(8,'minecraft:armor_stand'),'Pos':d_list([x+.5,1.5,12.5]),'Rotation':(9,(5,[180.0,0.0])),
                 'ShowArms':(1,1),'NoBasePlate':(1,1),'Invisible':(1,0),'NoGravity':(1,0),'Invulnerable':(1,0)}
            self.entities.append({'pos':d_list([x+.5,1.5,12.5]),'blockPos':i_list([x,1,12]),'nbt':(10,nbt)})
        for x in (10,14):self.fill(x,1,14,x,3,14,'stripped_spruce_log',axis='y')
        self.table(11,13,13,13);self.double_chest(11,1,10)
        for x in (11,13):
            for y in (1,2):self.barrel(x,y,14)
    def workshop(self):
        self.rug(2,3,5,5);self.rug(2,10,5,13);self.rug(10,10,13,13)
        for x,block in ((2,'crafting_table'),(3,'crafting_table'),(4,'cartography_table')):self.put(x,1,2,block)
        self.put(5,1,2,'loom',facing='south')
        self.fill(2,3,1,5,3,1,'bookshelf');self.plant(2,1,y=4)
        self.fill(10,0,1,14,0,5,'stone_bricks');self.fill(10,1,1,14,4,1,'stone_bricks')
        for x,block in ((11,'furnace'),(12,'blast_furnace'),(13,'smoker')):self.put(x,1,2,block,facing='south',lit=False)
        for x in range(11,14):self.stairs(x,3,2,'stone_brick','south')
        self.fill(13,4,2,13,7,2,'stone_bricks');self.put(12,1,4,'anvil',facing='east')
        self.put(2,1,12,'fletching_table');self.put(3,1,12,'stonecutter',facing='north')
        for x,z in ((4,13),(5,13),(5,12)):self.put(x,1,z,'spruce_log',axis='z')
        self.put(5,2,13,'spruce_log',axis='z');self.chair(2,10,'south')
        self.fill(10,1,14,10,4,14,'stripped_spruce_log',axis='y');self.fill(14,1,14,14,4,14,'stripped_spruce_log',axis='y')
        for x in range(11,14):self.barrel(x,3,14);self.slab(x,2,14,'spruce','top')
        self.table(11,13,13,13);self.double_chest(11,1,10)
        self.plant(5,1,y=4)
    def base(self):
        for x in (6,9):
            for z in range(1,15):self.put(x,0,z,'stone_bricks')
        for z in (6,9):
            for x in range(1,15):self.put(x,0,z,'stone_bricks')
        self.rug(2,2,5,5,'white','red');self.rug(2,10,5,13,'red','white')
        self.table(3,3,5,4)
        for x in range(3,6):self.chair(x,2,'north');self.chair(x,5,'south')
        self.hearth();self.chair(10,4,'west');self.table(10,2,10,2);self.lantern(10,2,2)
        self.fill(2,1,14,5,2,14,'bookshelf');self.put(4,1,12,'lectern',facing='north',has_book=False,powered=False)
        for x in range(2,5):self.chair(x,10,'south')
        self.barrel(2,1,12);self.plant(2,12)
        for x in range(10,14):self.barrel(x,1,14)
        self.plant(12,14,'flowering_azalea_bush');self.double_chest(11,1,11)
        self.barrel(10,1,10);self.banner(4,1)
    def structure_nbt(self):
        palette=[];indices={};blocks=[]
        # Include air explicitly so previews, entrances and full-room placement agree.
        for y in range(8):
            for z in range(16):
                for x in range(16):
                    state=self.blocks.get((x,y,z),('minecraft:air',()))
                    if state not in indices:
                        indices[state]=len(palette);tag={'Name':(8,state[0])}
                        if state[1]:tag['Properties']=(10,{k:(8,v) for k,v in state[1]})
                        palette.append(tag)
                    blocks.append({'pos':i_list([x,y,z]),'state':(3,indices[state])})
        return (10,'',{'DataVersion':(3,3955),'author':(8,"Adventurer's Bag / cozy lodge designs"),'size':i_list(SIZE),
                     'palette':(9,(10,palette)),'blocks':(9,(10,blocks)),'entities':(9,(10,self.entities))})

    def write(self):
        self.architecture();getattr(self,'treasury' if self.name=='treasure' else self.name)()
        root = self.structure_nbt()
        target=PACK/f'data/{NAMESPACE}/structure/rooms/{self.name}.nbt';target.parent.mkdir(parents=True,exist_ok=True);write_nbt(target,root)
        title,role,icon,price=ROOMS[self.name]
        definition={'name':title,'structure':f'{NAMESPACE}:rooms/{self.name}','icon':'minecraft:'+icon,'price':{'item':'minecraft:emerald','count':price},
                    'role':role,'starter':True,'floor_layer':0,'required_mods':[],'description':'Cozy medieval lodge: timber beams, pale plaster, lanterns and four connected entrances.'}
        meta=PACK/f'data/{NAMESPACE}/adventurersbag/rooms/{self.name}.json';meta.parent.mkdir(parents=True,exist_ok=True);meta.write_text(json.dumps(definition,indent=2)+'\n')
        stats={'name':title,'size':list(SIZE),'floor_layer':0,'non_air_blocks':sum(state[0]!='minecraft:air' for state in self.blocks.values()),'palette_entries':len(root[2]['palette'][1][1]),
               'entities':len(self.entities),'sha256':hashlib.sha256(target.read_bytes()).hexdigest()}
        (DESIGN/(self.name+'-layout.json')).write_text(json.dumps({'summary':stats,'blocks':[{'pos':list(p),'block':s[0],'properties':dict(s[1])} for p,s in sorted(self.blocks.items()) if s[0]!='minecraft:air']},indent=2)+'\n')
        return stats

def main():
    DESIGN.mkdir(parents=True,exist_ok=True);PACK.mkdir(parents=True,exist_ok=True)
    (PACK/'pack.mcmeta').write_text(json.dumps({'pack':{'pack_format':48,'description':"Adventurer's Lodge: four cozy medieval starter rooms"}},indent=2)+'\n')
    summaries=[Room(name).write() for name in ROOMS]
    archive=PACK.with_suffix('.zip')
    with zipfile.ZipFile(archive,'w',zipfile.ZIP_DEFLATED) as z:
        for f in sorted(PACK.rglob('*')):
            if f.is_file():z.write(f,f.relative_to(PACK))
    (DESIGN/'manifest.json').write_text(json.dumps(summaries,indent=2)+'\n')
    print(json.dumps(summaries,indent=2));print(archive)

if __name__=='__main__':main()
