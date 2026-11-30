"""Minimal lossless Java NBT codec for inspecting/patching structure templates."""
import gzip,struct,io
from pathlib import Path

def read_nbt(path):
    raw=Path(path).read_bytes(); compressed=raw[:2]==b'\x1f\x8b'; f=io.BytesIO(gzip.decompress(raw) if compressed else raw)
    def num(fmt):return struct.unpack('>'+fmt,f.read(struct.calcsize('>'+fmt)))[0]
    def string():return f.read(num('H')).decode('utf-8')
    def payload(t):
        if t in (1,2,3,4,5,6):return num({1:'b',2:'h',3:'i',4:'q',5:'f',6:'d'}[t])
        if t==7:return f.read(num('i'))
        if t==8:return string()
        if t==9:
            child=num('B');return (child,[payload(child) for _ in range(num('i'))])
        if t==10:
            result={}
            while (child:=num('B')):name=string();result[name]=(child,payload(child))
            return result
        if t in (11,12):return [num('i' if t==11 else 'q') for _ in range(num('i'))]
        raise ValueError(t)
    root=num('B');name=string();value=payload(root)
    if f.read():raise ValueError('Trailing NBT bytes')
    return (root,name,value),compressed

def write_nbt(path,root,compressed=True):
    f=io.BytesIO()
    def num(fmt,value):f.write(struct.pack('>'+fmt,value))
    def string(value):data=value.encode('utf-8');num('H',len(data));f.write(data)
    def payload(t,v):
        if t in (1,2,3,4,5,6):num({1:'b',2:'h',3:'i',4:'q',5:'f',6:'d'}[t],v)
        elif t==7:num('i',len(v));f.write(v)
        elif t==8:string(v)
        elif t==9:
            child,items=v;num('B',child);num('i',len(items))
            for item in items:payload(child,item)
        elif t==10:
            for name,(child,item) in v.items():num('B',child);string(name);payload(child,item)
            num('B',0)
        elif t in (11,12):
            num('i',len(v))
            for item in v:num('i' if t==11 else 'q',item)
        else:raise ValueError(t)
    num('B',root[0]);string(root[1]);payload(root[0],root[2]);raw=f.getvalue();Path(path).write_bytes(gzip.compress(raw,mtime=0) if compressed else raw)

if __name__=='__main__':
    import sys,pprint
    root,_=read_nbt(sys.argv[1]);data=root[2]
    print('root keys',list(data));print('size',data.get('size'))
    palette=data.get('palette',(9,(10,[])))[1][1]
    for block in data.get('blocks',(9,(10,[])))[1][1]:
        name=palette[block['state'][1]].get('Name',(8,''))[1]
        if 'drive' in name or 'interface' in name:
            print(name,'pos',block['pos']);pprint.pp(block.get('nbt'))
