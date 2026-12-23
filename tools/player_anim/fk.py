import math, numpy as np
def Rx(a): c,s=math.cos(a),math.sin(a); return np.array([[1,0,0],[0,c,-s],[0,s,c]])
def Ry(a): c,s=math.cos(a),math.sin(a); return np.array([[c,0,s],[0,1,0],[-s,0,c]])
def Rz(a): c,s=math.cos(a),math.sin(a); return np.array([[c,-s,0],[s,c,0],[0,0,1]])
def R(d): x,y,z=[math.radians(v) for v in d]; return Rz(z)@Ry(y)@Rx(x)
# java model space: y down, -z forward. bedrock pos y up.
def hands(body_rot, body_pos, ra, la, rpos=(0,0,0), lpos=(0,0,0)):
    bp=np.array([body_pos[0], -body_pos[1], body_pos[2]])
    Rb=R(body_rot)
    out=[]
    for piv,rot,off,hx in (((-5,2,0),ra,rpos,-1),((5,2,0),la,lpos,1)):
        o=np.array([off[0],-off[1],off[2]])
        p=bp+Rb@(np.array(piv,float)+o+R(rot)@np.array([hx,10,0.]))
        out.append(p)
    return out
def bend(th): r=math.radians(th); return (0, -(12-12*math.cos(r)), -12*math.sin(r))
if __name__=='__main__':
    for name,(b,ra,la) in {'ready':(0,(-50,-10,-22),(-50,10,22)),'raised':(-10,(-172,-4,-6),(-172,4,6)),'hit':(20,(-62,-12,-20),(-62,12,20))}.items():
        h=hands((b,0,0),bend(b),ra,la,(1,0,0),(-1,0,0))
        print(name,[np.round(x,1) for x in h], 'dist',round(np.linalg.norm(h[0]-h[1]),1))
