import json, math, numpy as np
from solve import bendpos
R=lambda v:[round(float(x),2) for x in v]
def drop(lx,lz,rx,rz):  # наскільки пояс нижче, щоб розставлені ноги стояли на землі
    f=lambda x,z:12*(1-math.cos(math.radians(x))*math.cos(math.radians(z)))
    return round(min(f(lx,lz),f(rx,rz)),2)
def clip(name,length,body,head,ra,la,legs,armpos=None):
    b={}
    b["body"]={"rotation":{k:[p,y,0] for k,(p,y) in body.items()},
               "position":{k:R(bendpos(p,y)[0]) for k,(p,y) in body.items()}}
    b["head"]={"rotation":{k:list(v) for k,v in head.items()}}
    b["rightArm"]={"rotation":{k:R(v) for k,v in ra.items()}}
    b["leftArm"]={"rotation":{k:R(v) for k,v in la.items()}}
    if armpos: b["rightArm"]["position"]={"0.0":[armpos,0,0]}; b["leftArm"]["position"]={"0.0":[-armpos,0,0]}
    b["rightLeg"]={"rotation":{k:[v[0],0,v[1]] for k,v in legs.items()}}
    b["leftLeg"]={"rotation":{k:[v[2],0,v[3]] for k,v in legs.items()}}
    b["root"]={"position":{k:[0,-drop(v[2],v[3],v[0],v[1]),0] for k,v in legs.items()}}
    return {"format_version":"1.8.0","animations":{"animation.hungrycows."+name:{"animation_length":length,"bones":b}}}
# --- стовбур (з відео Fij: замах за праве плече, удар навскіс униз, руки прямі, сокира застрягла, висмикнув) ---
T=json.load(open('tree3.json'))
ks=lambda t:("%.4f"%t).rstrip('0').rstrip('.') if t%1 else "%.1f"%t
body={ks(t):(p,y) for t,p,y,_,_ in T}
ra={ks(t):r for t,_,_,r,_ in T}; la={ks(t):l for t,_,_,_,l in T}
head={"0.0":[0,-8,0],"0.5":[-6,-45,0],"0.75":[2,-18,0],"1.0":[10,12,0],"1.25":[10,12,0],"1.4":[6,6,0]}
# ноги: (права x, права z, ліва x, ліва z) — широко, ліва (до дерева) трохи вперед; на ударі ширше (коліна «гнуться»)
legs={"0.0":(6,14,-8,-14),"0.5":(8,14,-6,-16),"1.0":(10,20,-12,-20),"1.25":(10,20,-12,-20),"1.4":(8,17,-10,-17)}
json.dump(clip("chop_tree",1.4,body,head,ra,la,legs),open('../../src/main/resources/assets/hungrycows/player_animations/chop_tree.json','w'),indent=1)
# --- колода (картинки Fij) + з відео: широка зігнута стійка, мить у дереві, ривок назад ---
body={"0.0":(0,0),"0.25":(-5,0),"0.5":(-10,0),"0.75":(8,0),"1.0":(25,0),"1.1":(28,0),"1.25":(27,0),"1.4":(14,0)}
ra={"0.0":[-48,-8,-18],"0.25":[-100,-27,8],"0.5":[-178,0,18],"0.75":[-100,-27,10],"1.0":[-55,-10,-18],"1.1":[-52,-10,-18],"1.25":[-53,-10,-18],"1.4":[-50,-10,-18]}
la={k:[v[0],-v[1],-v[2]] for k,v in ra.items()}
head={"0.0":[5,0,0],"0.25":[2,0,0],"0.5":[0,0,0],"0.75":[0,0,0],"1.0":[-5,0,0],"1.25":[-5,0,0],"1.4":[0,0,0]}
legs={"0.0":(0,9,0,-9),"0.5":(3,9,-3,-9),"1.0":(-3,13,3,-13),"1.25":(-3,13,3,-13),"1.4":(-1,11,1,-11)}
json.dump(clip("chop_log",1.4,body,head,ra,la,legs,armpos=1),open('../../src/main/resources/assets/hungrycows/player_animations/chop_log.json','w'),indent=1)
print("ok")
