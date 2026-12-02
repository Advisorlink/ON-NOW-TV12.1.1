from PIL import Image, ImageDraw, ImageFont, ImageFilter
A='/app/android/onnowtv-launcher/app/src/main/res/font/'
B=lambda s: ImageFont.truetype(A+'roboto_bold.ttf',s); Rg=lambda s: ImageFont.truetype(A+'roboto_regular.ttf',s)
t=Image.open('tile_raw.jpg').convert('RGB').crop((53,97,1210,748)).resize((1672,941),Image.LANCZOS); t.save('games-night-tile.png')
b=Image.open('back_raw.jpg').convert('RGB'); s=1920/b.width; b=b.resize((1920,round(b.height*s)),Image.LANCZOS); b=b.crop((0,170,1920,1250)).convert('RGBA')
g=Image.new('RGBA',(1920,1)); px=g.load()
for x in range(1920):
    a=248 if x<980 else max(0,int(248*(1-(x-980)/380)))
    px[x,0]=(5,7,26,a)
b.alpha_composite(g.resize((1920,1080)))
v=Image.new('RGBA',(1,1080)); pv=v.load()
for y in range(1080): pv[0,y]=(5,7,26,int(150*max(0,(y-760)/320)))
b.alpha_composite(v.resize((1920,1080)))
d=ImageDraw.Draw(b); x=110; CY=(0x4F,0xE3,0xFF); PK=(0xFF,0x4F,0xC8)
def spaced(x,y,t,f,fill,tr):
    for c in t: d.text((x,y),c,font=f,fill=fill); x+=d.textlength(c,font=f)+tr
    return x
def wrap(t,f,mx):
    o=[];l=''
    for w in t.split():
        c=(l+' '+w).strip()
        if d.textlength(c,font=f)>mx and l: o.append(l); l=w
        else: l=c
    return o+[l]
y=188
spaced(x,y,'ON NOW TV',B(30),CY,7); y+=44
f=B(104); d.text((x,y),'Games ',font=f,fill='white'); gx=x+d.textlength('Games ',font=f); d.text((gx,y),'Night',font=f,fill=PK); ex=gx+d.textlength('Night',font=f)
pf=B(26); pw=sum(d.textlength(c,font=pf)+4 for c in 'COMING SOON')+44
d.rounded_rectangle((ex+34,y+42,ex+34+pw,y+92),25,outline=CY,width=3); spaced(ex+56,y+52,'COMING SOON',pf,CY,4); y+=132
d.rectangle((x,y,x+150,y+5),fill=PK); y+=28
f=Rg(35)
for l in wrap('Get the kids together, pull the whole family in, or relive your childhood with the classic board games you grew up on.',f,880): d.text((x,y),l,font=f,fill=(232,236,250)); y+=47
y+=14; f=B(35)
for l in wrap('Super easy: scan the QR code and On Now TV turns your phone into the controller.',f,880): d.text((x,y),l,font=f,fill=CY); y+=47
print(y)
b.convert('RGB').save('games-night-home.jpg',quality=92)
