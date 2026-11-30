"""Exact plan-view previews read from the authored NBT (not generated concepts)."""
from pathlib import Path
from zipfile import ZipFile
from io import BytesIO
from PIL import Image, ImageDraw, ImageFont
import sys
sys.path.insert(0,str(Path(__file__).resolve().parent))
from inspect_room_nbt import read_nbt
from build_lodge_rooms import ROOT,PACK,DESIGN,NAMESPACE,ROOMS
TILE=32
FONT=ImageFont.load_default(size=15)
TITLE=ImageFont.load_default(size=21)

def main(assets):
    textures=ZipFile(assets);cache={}
    def tile(name):
        key=name
        if key in cache:return cache[key].copy()
        name=name.replace('minecraft:','')
        if name.endswith('_carpet'):name=name.replace('_carpet','_wool')
        elif name.endswith('_stairs'):name=name.replace('_stairs','_planks') if name.split('_')[0] in ('spruce','dark','oak') else name.replace('_stairs','s')
        elif name.endswith('_slab'):name=name.replace('_slab','_planks') if name.split('_')[0] in ('spruce','dark','oak') else name.replace('_slab','')
        special={'barrel':'barrel_top','chest':'oak_planks','red_bed':'red_wool','lectern':'oak_planks','loom':'loom_top','cartography_table':'cartography_table_top','crafting_table':'crafting_table_top','fletching_table':'fletching_table_top','furnace':'furnace_top','blast_furnace':'blast_furnace_top','smoker':'smoker_top','stonecutter':'stonecutter_top','dark_oak_log':'dark_oak_log_top','stripped_spruce_log':'stripped_spruce_log_top','spruce_log':'spruce_log_top','anvil':'anvil_top','iron_bars':'iron_block','campfire':'stone_bricks','chain':'spruce_planks','lantern':'spruce_planks','red_wall_banner':'red_wool'}
        name=special.get(name,name)
        try:im=Image.open(BytesIO(textures.read('assets/minecraft/textures/block/'+name+'.png'))).convert('RGB').crop((0,0,16,16)).resize((TILE,TILE),Image.Resampling.NEAREST)
        except KeyError:im=Image.new('RGB',(TILE,TILE),'#647248' if 'potted' in name else '#765333')
        cache[key]=im;return im.copy()
    sheet=Image.new('RGB',(1152,1250),'#292824');draw=ImageDraw.Draw(sheet)
    for index,(name,(title,_,_,_)) in enumerate(ROOMS.items()):
        root,_=read_nbt(PACK/f'data/{NAMESPACE}/structure/rooms/{name}.nbt');root=root[2];palette=root['palette'][1][1];blocks={}
        for entry in root['blocks'][1][1]:
            x,y,z=entry['pos'][1][1];p=palette[entry['state'][1]];block=p['Name'][1]
            if y<=2 and block!='minecraft:air':
                previous=blocks.get((x,z))
                if previous is None or previous[0]<y:blocks[x,z]=(y,block,p.get('Properties',(10,{}))[1])
        canvas=Image.new('RGB',(512,512),'#423424');d=ImageDraw.Draw(canvas)
        for z in range(16):
            for x in range(16):
                y,block,props=blocks[x,z];canvas.paste(tile(block),(x*TILE,z*TILE));label=''
                if block.endswith('chest'):
                    d.rectangle((x*TILE+3,z*TILE+4,x*TILE+29,z*TILE+27),fill='#ac702d',outline='#332419',width=2);d.rectangle((x*TILE+14,z*TILE+14,x*TILE+17,z*TILE+19),fill='#d8c887')
                elif block.endswith('red_bed') and props.get('part',(8,''))[1]=='head':d.rectangle((x*TILE+2,z*TILE+1,x*TILE+29,z*TILE+9),fill='#efebe1')
                elif block.endswith('lantern') or block.endswith('campfire'):
                    d.ellipse((x*TILE+8,z*TILE+8,x*TILE+24,z*TILE+24),fill='#ffba43',outline='#563e21',width=2)
                elif 'potted_' in block:d.ellipse((x*TILE+6,z*TILE+6,x*TILE+26,z*TILE+26),fill='#419448',outline='#c17f5a',width=3)
                elif block.endswith('lectern'):label='L'
                elif block.endswith('anvil'):label='A'
                if label:d.text((x*TILE+10,z*TILE+6),label,font=FONT,fill='white',stroke_width=1,stroke_fill='black')
                d.rectangle((x*TILE,z*TILE,x*TILE+31,z*TILE+31),outline='#00000022',width=1)
        # Empty stands are entities, therefore explicitly marked in the plan.
        for entity in root['entities'][1][1]:
            x,y,z=entity['pos'][1][1];px,pz=int(x*TILE),int(z*TILE)
            d.line((px,pz-10,px,pz+10),fill='#e5c38b',width=3);d.line((px-7,pz-6,px+7,pz-6),fill='#e5c38b',width=3)
        for n in range(16):
            # Redrawn lattice is an exact one-block grid.
            d.line((0,n*TILE,512,n*TILE),fill='#302a2440');d.line((n*TILE,0,n*TILE,512),fill='#302a2440')
        canvas.save(DESIGN/(name+'-floorplan.png'))
        left=24+(index%2)*568;top=20+(index//2)*605
        draw.text((left,top),title,font=TITLE,fill='#f2e6cf')
        draw.text((left,top+30),'NORTH ↑   •   exact NBT footprint, 16 × 16',font=FONT,fill='#c9bfae')
        sheet.paste(canvas,(left,top+60))
    draw.text((24,1230),'Floor-level layout; roof and overhead fixtures omitted. Generated from the delivered NBT files.',font=FONT,fill='#cabfa9')
    sheet.save(DESIGN/'all-room-floorplans.png')
    print(DESIGN/'all-room-floorplans.png')
if __name__ == '__main__':
    from argparse import ArgumentParser

    parser = ArgumentParser(description=__doc__)
    parser.add_argument('minecraft_client_jar', type=Path)
    main(parser.parse_args().minecraft_client_jar)
