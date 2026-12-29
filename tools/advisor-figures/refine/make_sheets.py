"""Combine the original portraits and actual exported model renders."""
from pathlib import Path
from PIL import Image,ImageDraw,ImageFont
D=Path(__file__).parent
O=D/'output'
names=['politik','handel','forschung']
labels=['Zielporträt','Ruhe','Drehung (27° Ansicht)','Blinzeln','Sprechen (AA)']
font=ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf',16)
w,h=280,350
rows=[]
for n in names:
 sheet=Image.new('RGB',(5*w, h+48),'#222630')
 d=ImageDraw.Draw(sheet)
 ref=Image.open(D/'input'/f'{n}-portrait.png').convert('RGB')
 ref.thumbnail((w,h))
 sheet.paste(ref,((w-ref.width)//2,(h-ref.height)//2))
 for j,pose in enumerate(['front','quarter','blink','speak'],1):
  im=Image.open(O/f'{n}-refined-{pose}.png').convert('RGB').resize((w,h),Image.Resampling.LANCZOS)
  sheet.paste(im,(j*w,0))
 for j,l in enumerate(labels):
  d.text((j*w+12,h+9),l,font=font,fill='#eeeeee')
 d.text((12,h+29),n.capitalize()+' · Blender-Render des exportierten GLB',font=font,fill='#b5bac6')
 sheet.save(O/f'{n}-sheet.png',optimize=True)
 rows.append(sheet)
overview=Image.new('RGB',(5*w,3*(h+48)),'#222630')
for i,r in enumerate(rows):overview.paste(r,(0,i*(h+48)))
overview.save(O/'comparison.png',optimize=True)
