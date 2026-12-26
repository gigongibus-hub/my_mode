import numpy as np, json
from solve import hands2, bendpos
from fk import R
def axe(p,y,ra):  # куди дивиться руків'я сокири (від кисті), у системі гравця
    Rb=R((p,y,0)); return Rb@R(ra)@np.array([0,0,-1.])
def cost(p,y,ra,la,tg,ad,prev,wa):
    r,l=hands2(p,y,ra,la); m=(r+l)/2
    a=axe(p,y,ra); a2=axe(p,y,la)
    d=np.array(ad,float); d/=np.linalg.norm(d)
    c=np.linalg.norm(m-tg)*1.5+max(0,np.linalg.norm(r-l)-3)*3+max(0,r[0]-l[0]+0.5)*4
    c+=wa*np.linalg.norm(a-d)*5
    if prev is not None: c+=0.01*(np.abs(ra-prev[0]).sum()+np.abs(la-prev[1]).sum())
    return c
def solve(p,y,tg,ad,prev,seed,wa=1):
    rng=np.random.default_rng(seed); best=None
    for i in range(40000):
        if prev is not None and i%2: ra=prev[0]+rng.normal(0,30,3); la=prev[1]+rng.normal(0,30,3)
        else: ra=rng.uniform([-200,-90,-70],[30,90,70]); la=rng.uniform([-200,-90,-70],[30,90,70])
        c=cost(p,y,ra,la,tg,ad,prev,wa)
        if best is None or c<best[0]: best=(c,ra,la)
    c,ra,la=best
    for st in (6,3,1.5,0.7,0.3):
        for _ in range(800):
            a=ra+rng.normal(0,st,3); b=la+rng.normal(0,st,3); cc=cost(p,y,a,b,tg,ad,prev,wa)
            if cc<c: c,ra,la=cc,a,b
    return c,np.round(ra),np.round(la)
# (час, нахил, поворот тулуба, кулаки, напрям сокири: x+ ліворуч, y+ донизу, z+ назад)
keys=[
 (0.0,   8,  10, (-3, 10, -8), (-0.3,-0.7,-0.6)),   # тримає навскіс перед собою
 (0.25,  2,  32, (-7,  1, -4), ( 0.0,-0.9, 0.3)),   # піднімає праворуч
 (0.5,  -6,  66, (-12, -7,  1), ( 0.7,-0.2, 0.7)),   # сокира за головою, кулаки біля правого вуха
 (0.625,-2,  45, (-7, -4, -4), ( 0.3,-0.8, 0.5)),   # пішов удар
 (0.75,  8,  24, (-4,  3, -9), ( 0.6,-0.7,-0.2)),   # перед грудьми, сокира вгору-ліворуч
 (0.875,22,   4, (-1, 10,-11), ( 0.6, 0.0,-0.8)),   # на рівні пояса, сокира впоперек
 (1.0,  36, -15, ( 1, 13,-10), ( 0.25,0.35,-0.9)),  # удар: руки прямі, лезо низько в стовбурі
 (1.1,  38, -17, ( 1.5,13.5,-10),(0.25,0.4,-0.9)),
 (1.25, 37, -16, ( 1, 13.3,-10),(0.25,0.38,-0.9)),
 (1.4,  26,  -8, ( 0, 10, -7), ( 0.2,-0.2,-0.95)), # висмикнув
]
prev=None; out=[]
for t,p,y,tg,ad in keys:
    c,ra,la=solve(p,y,np.array(tg,float),ad,prev,int(t*1000)+11); prev=(ra,la)
    r,l=hands2(p,y,ra,la); out.append((t,p,y,ra,la))
    print(t,round(c,2),ra,la,'кулаки',np.round((r+l)/2,1),'щілина',round(float(np.linalg.norm(r-l)),1),'сокира',np.round(axe(p,y,ra),2),'/',np.round(axe(p,y,la),2))
worst=0;cross=-9
for i in range(len(out)-1):
    a,b=out[i],out[i+1]
    for k in np.linspace(0,1,9):
        f=lambda u,v:u+(v-u)*k
        r,l=hands2(f(a[1],b[1]),f(a[2],b[2]),f(a[3],b[3]),f(a[4],b[4])); worst=max(worst,np.linalg.norm(r-l)); cross=max(cross,r[0]-l[0])
print('worst gap',round(float(worst),2),'cross',round(float(cross),2))
json.dump([[t,p,y,[float(v) for v in ra],[float(v) for v in la]] for t,p,y,ra,la in out],open('tree3.json','w'))
