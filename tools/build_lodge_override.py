"""Package lodge designs as vanilla resource overrides for the four built-in room kinds."""
from pathlib import Path
from copy import deepcopy
import json, sys, zipfile
sys.path.insert(0,str(Path(__file__).resolve().parent))
from inspect_room_nbt import read_nbt, write_nbt
from build_lodge_rooms import ROOT, PACK

COLORS=('black','blue','brown','cyan','gray','green','light_blue','light_green','magenta','orange','pink','purple','red','white','yellow')
TARGET=ROOT/'examples/room-packs/adventurers-lodge-builtin-replacement'

def source(name):return read_nbt(PACK/f'data/adventurers_lodge/structure/rooms/{name}.nbt')[0]
def save(path,root):
    target=TARGET/'data/adventurersbag/structure/rooms/full'/path
    target.parent.mkdir(parents=True,exist_ok=True);write_nbt(target,root)

def main():
    TARGET.mkdir(parents=True,exist_ok=True)
    (TARGET/'pack.mcmeta').write_text(json.dumps({'pack':{'pack_format':48,'description':"Adventurer's Lodge — replaces built-in bedroom, treasury, workshop and all base-room colors"}},indent=2)+'\n')
    save('bedroom.nbt',source('bedroom'));save('treasure_room.nbt',source('treasure'))
    # The built-in workshop starts at Y=63. Add one air layer so its floor remains Y=64.
    root=source('workshop');data=root[2];palette=data['palette'][1][1]
    air=next(i for i,p in enumerate(palette) if p['Name'][1]=='minecraft:air')
    for block in data['blocks'][1][1]:block['pos'][1][1][1]+=1
    for x in range(16):
        for z in range(16):data['blocks'][1][1].append({'pos':(9,(3,[x,0,z])),'state':(3,air)})
    data['size'][1][1][1]+=1
    save('workshop.nbt',root)
    base=source('base')
    for color in COLORS:
        room=deepcopy(base);minecraft_color='lime' if color=='light_green' else color
        for entry in room[2]['palette'][1][1]:
            name=entry['Name'][1]
            if name=='minecraft:red_carpet':entry['Name']=(8,f'minecraft:{minecraft_color}_carpet')
            elif name=='minecraft:red_wall_banner':entry['Name']=(8,f'minecraft:{minecraft_color}_wall_banner')
            elif color=='white' and name=='minecraft:white_carpet':entry['Name']=(8,'minecraft:light_gray_carpet')
        save(f'base/{color}.nbt',room)
    archive=TARGET.with_suffix('.zip')
    with zipfile.ZipFile(archive,'w',zipfile.ZIP_DEFLATED) as z:
        for f in sorted(TARGET.rglob('*')):
            if f.is_file():z.write(f,f.relative_to(TARGET))
    print(archive)

if __name__=='__main__':main()
