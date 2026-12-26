import json,glob,re,sys
NEU=sys.argv[1]+'/items/'  # folder of NotEnoughUpdates-REPO
D={}
for f in glob.glob(NEU+'*.json'):
    d=json.load(open(f,encoding='utf-8')); D[d['internalname']]=d
def name(i):
    if i=='SKYBLOCK_COIN': return 'Coins'
    n=re.sub('§.','',D[i]['displayname']) if i in D else i.replace('_',' ').title()
    n=n.replace('[Lvl {LVL}] ','')
    n=re.sub(r'[^\x20-\x7e]','',n).strip()
    if ';' in i: n+=' Pet'
    return re.sub(' +',' ',n)
def cat(i,lore):
    if ';' in i: return 'PETS'
    if re.search(r'DRILL_\d$|^DIVAN_DRILL$',i): return 'DRILLS'
    if re.search(r'DRILL_ENGINE|FUEL_TANK|OMELETTE|SEASONING|KEYCHAIN',i): return 'DRILL_PARTS'
    if re.search(r'^PERFECT_\w+_GEM$',i): return 'GEMSTONES'
    if 'REFORGE STONE' in lore: return 'REFORGES'
    if 'ACCESSORY' in lore: return 'ACCESSORIES'
    if re.search(r'BOOTS|CHESTPLATE|LEGGINGS|HELMET|BELT|CLOAK|GLOVES|NECKLACE',lore): return 'ARMOR'
    if re.search(r'REFINED_|_PLATE$|MIXTURE|AMALGAMATION|HANDLE|POWER_CRYSTAL|GEMSTONE_CHAMBER',i): return 'MATERIALS'
    return 'OTHER'
out=[];names={}
for k,d in D.items():
    for r in d.get('recipes',[]):
        if r.get('type')!='forge': continue
        lore=re.sub('§.','',d['lore'][-1]) if d.get('lore') else ''
        inp={}
        for x in r['inputs']:
            i,n=x.rsplit(':',1); inp[i]=inp.get(i,0)+float(n)
        m=re.search(r'HotM (\d+)',d.get('crafttext',''))
        o=r.get('overrideOutputId') or k
        out.append(dict(id=o,name=name(o),category=cat(o,lore),count=int(float(r['count'])),seconds=int(r['duration']),hotm=int(m[1]) if m else 0,
            inputs=[dict(id=i,name=name(i),count=int(n)) for i,n in inp.items()]))
out.sort(key=lambda r:r['id'])
p='src/main/resources/assets/skytrack/forge.json'
open(p,'w').write('[\n'+',\n'.join(json.dumps(r,separators=(',',':')) for r in out)+'\n]\n')
from collections import Counter
print(len(out),Counter(r['category'] for r in out)); 
