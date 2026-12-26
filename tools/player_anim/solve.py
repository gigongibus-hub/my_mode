import numpy as np, math
from fk import R, Rx
def bendpos(pitch, yaw):
    # тулуб гнеться в поясі: шия зсувається так, щоб пояс (12 пікс. під шиєю) лишався над ногами
    Rb=R((pitch,yaw,0)); w=Rb@np.array([0,12.,0])
    off=np.array([0,12.,0])-w      # java (y донизу)
    return (off[0], -off[1], off[2]), Rb
def hands2(pitch,yaw,ra,la):
    pos,Rb=bendpos(pitch,yaw); bp=np.array([pos[0],-pos[1],pos[2]])
    r=bp+Rb@(np.array([-5,2,0.])+R(ra)@np.array([-1,10,0.]))
    l=bp+Rb@(np.array([5,2,0.])+R(la)@np.array([1,10,0.]))
    return r,l
def solve(pitch,yaw,target,seed=0,iters=40000):
    rng=np.random.default_rng(seed); best=None
    for i in range(iters):
        ra=rng.uniform([-180,-90,-60],[60,90,60]); la=rng.uniform([-180,-90,-60],[60,90,60])
        r,l=hands2(pitch,yaw,ra,la); m=(r+l)/2
        cost=np.linalg.norm(m-target)+max(0,np.linalg.norm(r-l)-3)*2+max(0,r[0]-l[0]+0.5)*3+0.002*(abs(ra).sum()+abs(la).sum())
        if best is None or cost<best[0]: best=(cost,ra,la)
    c,ra,la=best
    for step in (8,4,2,1,0.5):  # уточнити
        for _ in range(400):
            ra2=ra+rng.normal(0,step,3); la2=la+rng.normal(0,step,3)
            r,l=hands2(pitch,yaw,ra2,la2); m=(r+l)/2
            cost=np.linalg.norm(m-target)+max(0,np.linalg.norm(r-l)-3)*2+max(0,r[0]-l[0]+0.5)*3+0.002*(abs(ra2).sum()+abs(la2).sum())
            if cost<c: c,ra,la=cost,ra2,la2
    r,l=hands2(pitch,yaw,ra,la)
    return c,np.round(ra),np.round(la),np.round(r,1),np.round(l,1)
if __name__=='__main__':
    for name,p,y,t in (('ready',5,10,(-4,9,-8)),('windup',8,35,(-11,1,2)),('hit',35,-15,(0,16,-9))):
        print(name,solve(p,y,np.array(t,float)))
