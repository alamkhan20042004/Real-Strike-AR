from pathlib import Path
from reportlab.pdfgen.canvas import Canvas
from reportlab.lib.pagesizes import A4
from reportlab.lib.units import mm
from reportlab.lib.colors import HexColor, black, white
from reportlab.graphics.barcode.qr import QrCodeWidget
from reportlab.graphics.shapes import Drawing
from reportlab.graphics import renderPDF

OUT=Path(__file__).with_name("RealStrikeAR_Player_Tags.pdf")
c=Canvas(str(OUT), pagesize=A4)
c.setTitle("Real Strike AR - Printable player tags")
c.setAuthor("Real Strike AR")
W,H=A4
groups=[["PRACTICE","01","02","03"],["04","05","06","07"],["08","09","10","11"],["12"]]
def text(x,y,s,size=10,font="Helvetica",color=black):
    c.setFillColor(color);c.setFont(font,size);c.drawString(x,y,s)
def card(x,y,key):
    w,h=89*mm,108*mm
    c.setStrokeColor(HexColor("#9cabab"));c.setDash(4,3);c.rect(x,y,w,h,stroke=1,fill=0);c.setDash()
    c.setFillColor(white);c.rect(x+2*mm,y+2*mm,w-4*mm,h-4*mm,fill=1,stroke=0)
    c.setFillColor(HexColor("#071517"));c.setFont("Helvetica-Bold",12)
    c.drawCentredString(x+w/2,y+h-9*mm,"REAL STRIKE AR")
    c.setFont("Helvetica-Bold",19)
    c.drawCentredString(x+w/2,y+h-19*mm,"PRACTICE" if key=="PRACTICE" else f"PLAYER {key}")
    qr=QrCodeWidget("REALSTRIKE:"+key,barLevel="M",barBorder=4)
    size=68*mm
    bounds=qr.getBounds();d=Drawing(size,size,transform=[size/(bounds[2]-bounds[0]),0,0,size/(bounds[3]-bounds[1]),0,0])
    d.add(qr);renderPDF.draw(d,c,x+(w-size)/2,y+17*mm)
    c.setFillColor(HexColor("#25494d"));c.setFont("Helvetica",9)
    c.drawCentredString(x+w/2,y+10*mm,"Game tag only - keep visible and flat")
    c.setFont("Helvetica",8);c.drawCentredString(x+w/2,y+6*mm,"Do not fold or cover the QR code.")

for page,keys in enumerate(groups,1):
    text(12*mm,H-15*mm,"REAL STRIKE AR  /  PLAYER TAGS",16,"Helvetica-Bold",HexColor("#071517"))
    text(12*mm,H-22*mm,"Print at actual size (100%). Cut along the dashed lines.",10)
    text(12*mm,H-28*mm,"Assign each player the number displayed in the game lobby.",10)
    for i,key in enumerate(keys):
        card((12+97*(i%2))*mm,H-(38+108+115*(i//2))*mm,key)
    if page==4:
        text(12*mm,H-161*mm,"How to test",15,"Helvetica-Bold",HexColor("#071517"))
        for i,line in enumerate(["1. Each player joins the same private Wi-Fi room.",
                                 "2. Hold or attach only the assigned printed tag.",
                                 "3. Stand still in a clear area; allow camera access.",
                                 "4. Center another consenting player's tag and tap TAG.",
                                 "5. Stop moving and lower your phone when eliminated."]):
            text(12*mm,H-(172+i*8)*mm,line,11)
    text(12*mm,8*mm,f"Version 0.1  |  Sheet {page} of {len(groups)}",9,color=HexColor("#25494d"))
    c.showPage()
c.save()
print(OUT)
