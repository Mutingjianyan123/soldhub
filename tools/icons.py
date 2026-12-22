from PIL import Image,ImageDraw
from pathlib import Path
root=Path(__file__).resolve().parents[1]
s=24
size=24*s
i=Image.new('RGBA',(size,size))
d=ImageDraw.Draw(i)
d.rounded_rectangle((0,0,size-1,size-1),radius=6.3*s,fill='#106D5A')
def bezier(a,b,c):
 return [tuple(((1-t/16)**2*a[k]+2*(1-t/16)*t/16*b[k]+(t/16)**2*c[k]) for k in [0,1]) for t in range(17)]
path=[(10.2,13.5),(8.4,13.5)]+bezier((8.4,13.5),(5.6,13.5),(5.6,10.6))+bezier((5.6,8.3),(5.6,5.5),(8.4,5.5))+bezier((14.9,5.5),(17.6,5.5),(17.6,8.8))
def stroke(pts,c):
 p=[(round(x*s),round(y*s)) for x,y in pts]
 r=int(.925*s)
 d.line(p,fill=c,width=r*2,joint='curve')
 for x,y in [p[0],p[-1]]:d.ellipse((x-r,y-r,x+r,y+r),fill=c)
stroke(path,'white')
stroke([(24-x,24-y) for x,y in path],'#B9F0D7')
stroke([(10,14),(14,10)],'white')
i.resize((512,512),Image.Resampling.LANCZOS).save(root/'plugin/plugins/jianlian/assets/icon.png')
i.resize((256,256),Image.Resampling.LANCZOS).save(root/'desktop/icon.ico',sizes=[(n,n) for n in [16,24,32,48,64,128,256]])
