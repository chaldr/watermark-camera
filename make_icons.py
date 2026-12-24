from PIL import Image, ImageDraw, ImageFont
import math, os

S=512
def font(sz,bold=True):
    paths=["/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
           "/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc"]
    for p in paths:
        if os.path.exists(p):
            try: return ImageFont.truetype(p,sz)
            except: pass
    return ImageFont.load_default()

def cjk(sz):
    for p in ["/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc",
              "/usr/share/fonts/truetype/noto/NotoSansCJK-Bold.ttc"]:
        if os.path.exists(p):
            return ImageFont.truetype(p,sz)
    return font(sz)

def gradient(w,h,top,bottom):
    img=Image.new('RGB',(w,h))
    d=ImageDraw.Draw(img)
    for y in range(h):
        t=y/h
        d.line([(0,y),(w,y)],fill=tuple(int(top[i]+(bottom[i]-top[i])*t) for i in range(3)))
    return img

def rounded_mask(size,r):
    m=Image.new('L',(size,size),0)
    ImageDraw.Draw(m).rounded_rectangle([0,0,size-1,size-1],r,fill=255)
    return m

def finish(img):
    out=Image.new('RGBA',(S,S),(0,0,0,0))
    out.paste(img,(0,0),rounded_mask(S,110))
    return out

def camera_body(d,cx,cy,w,h,body,lens,ring):
    x0,y0,x1,y1=cx-w//2,cy-h//2,cx+w//2,cy+h//2
    d.rounded_rectangle([cx-w//5,y0-34,cx+w//5,y0+8],16,fill=body)  # hump
    d.rounded_rectangle([x0,y0,x1,y1],42,fill=body)
    r=h//3
    d.ellipse([cx-r,cy-r,cx+r,cy+r],fill=lens,outline=ring,width=14)
    r2=r//2
    d.ellipse([cx-r2,cy-r2,cx+r2,cy+r2],fill=(30,90,160))
    d.ellipse([cx-r2//2-14,cy-r2//2-14,cx-r2//2+8,cy-r2//2+8],fill=(200,230,255))
    d.ellipse([x1-58,y0+26,x1-30,y0+54],fill=(255,193,7))  # flash dot

icons=[]

# 1 深蓝底 + 白相机 + 黄水印条
img=gradient(S,S,(14,58,110),(6,24,52)); d=ImageDraw.Draw(img,'RGBA')
camera_body(d,256,225,360,250,(245,248,252),(10,30,60),(255,193,7))
d.rounded_rectangle([86,392,426,452],14,fill=(0,0,0,150))
d.rectangle([86,392,100,452],fill=(255,193,7))
for i,ww in enumerate([250,190]):
    d.rounded_rectangle([122,406+i*24,122+ww,418+i*24],6,fill=(255,255,255,230))
icons.append(finish(img))

# 2 黄底 + 深蓝相机 + 定位针
img=gradient(S,S,(255,213,79),(255,152,0)); d=ImageDraw.Draw(img,'RGBA')
camera_body(d,256,240,370,260,(11,30,58),(255,255,255),(255,255,255))
# location pin bottom-right
px,py=392,392
d.ellipse([px-52,py-52,px+52,py+52],fill=(211,47,47),outline=(255,255,255),width=8)
d.polygon([(px-36,py+34),(px+36,py+34),(px,py+96)],fill=(211,47,47))
d.ellipse([px-20,py-20,px+20,py+20],fill=(255,255,255))
icons.append(finish(img))

# 3 深蓝底 + 水印字样大字
img=gradient(S,S,(13,42,84),(5,16,38)); d=ImageDraw.Draw(img,'RGBA')
d.rounded_rectangle([56,96,456,416],36,outline=(255,193,7),width=10)
f=cjk(150)
d.text((256,215),"水印",font=f,fill=(255,255,255),anchor="mm")
f2=cjk(64)
d.text((256,345),"相机",font=f2,fill=(255,193,7),anchor="mm")
d.ellipse([396,116,428,148],fill=(255,193,7))
icons.append(finish(img))

# 4 极简线条相机 + 经纬线
img=gradient(S,S,(16,64,120),(8,32,68)); d=ImageDraw.Draw(img,'RGBA')
for i in range(-2,3):  # lat/lon grid
    x=256+i*86
    d.arc([x-150,56,x+150,456],90,270,fill=(255,255,255,50),width=3)
    y=256+i*86
    d.line([(56,y),(456,y)],fill=(255,255,255,40),width=3)
camera_body(d,256,256,350,245,(255,255,255),(8,32,68),(255,193,7))
icons.append(finish(img))

# grid preview with labels
cell=340; pad=30; label_h=54
W=cell*2+pad*3; H=(cell+label_h)*2+pad*3
sheet=Image.new('RGB',(W,H),(240,242,245))
sd=ImageDraw.Draw(sheet)
labels=["1 深蓝相机+水印条","2 黄底相机+定位针","3 水印大字","4 经纬线极简"]
lf=cjk(30)
for i,ic in enumerate(icons):
    x=pad+(i%2)*(cell+pad); y=pad+(i//2)*(cell+label_h+pad)
    sheet.paste(ic.resize((cell,cell)),(x,y),ic.resize((cell,cell)))
    sd.text((x+cell//2,y+cell+8),labels[i],font=lf,fill=(30,30,30),anchor="ma")
    ic.save(f"icon-option-{i+1}.png")
sheet.save("icon-options.png")
print("done")
