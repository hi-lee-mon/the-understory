#!/usr/bin/env python3
"""The Understory の font 資産を生成する。

入力は Rounded Mplus 1c Regular（SIL OFL 1.1）を母型にしたproject-frozen sourceで、
`work/assets/generator_inputs/fonts/understory_body_source.ttf` に固定する。productionの
`body.ttf` は入力に使わない。生成物は
- body.ttf: 本文用（外形は入力のまま、同梱名だけ調整）
- faded.ttf: 読めるが崩れた日本語用の派生字形
- cipher.ttf: 46清音+PUA部品/記号を幾何学的な行列文字へ置き換えた幻想文字

実行例:
  python3 scripts/generate_understory_fonts.py [--output-root /tmp/font-out]
fontTools が必要。`recalcTimestamp=False` で開き、保存時刻をbytesへ混ぜない。
"""
import argparse, math, hashlib
from fontTools.ttLib import TTFont
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools import subset
from fontTools.ttLib.tables.otBase import USE_HARFBUZZ_REPACKER

from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSET_ROOT = ROOT / 'mod/src/main/resources/assets/understory'
INPUT = ROOT / 'work/assets/generator_inputs/fonts/understory_body_source.ttf'

def copy_font():
    expected = INPUT.with_name(INPUT.name + '.sha256').read_text().strip()
    actual = hashlib.sha256(INPUT.read_bytes()).hexdigest()
    if actual != expected:
        raise ValueError(f'font入力のsha256が一致しません: {INPUT}')
    return TTFont(INPUT, recalcTimestamp=False)

def set_family(font, family, full, ps, extra_copy):
    name=font['name']
    def setn(nid, value):
        name.setName(value, nid, 3, 1, 0x409)
        name.setName(value, nid, 1, 0, 0)
    setn(0, 'Copyright 2016 The Rounded M+ Project Authors. '+extra_copy)
    setn(1,family); setn(4,full); setn(6,ps)
    setn(3,ps+'-understory')
    setn(16,family); setn(17,'Regular')

def stable(seed):
    return int(hashlib.sha256(seed.encode()).hexdigest()[:12],16)/float(0xffffffffffff)

def make_faded(font_dir: Path):
    font=copy_font(); glyf=font['glyf']
    for glyph_name in font.getGlyphOrder():
        glyph=glyf[glyph_name]
        if glyph.numberOfContours<=0 or glyph.isComposite() or not hasattr(glyph,'coordinates'):
            continue
        xMin,yMin,xMax,yMax=(getattr(glyph,'xMin',0),getattr(glyph,'yMin',0),getattr(glyph,'xMax',0),getattr(glyph,'yMax',0))
        cx=(xMin+xMax)/2; cy=(yMin+yMax)/2
        r1=stable(glyph_name+'a'); r2=stable(glyph_name+'b'); r3=stable(glyph_name+'c'); r4=stable(glyph_name+'d')
        angle=math.radians((r1-0.5)*10.0)
        sx=0.93+r2*0.14; sy=0.91+r3*0.16
        shear=(r4-0.5)*0.24
        dx=(stable(glyph_name+'x')-0.5)*44
        dy=(stable(glyph_name+'y')-0.5)*36
        ca=math.cos(angle); sa=math.sin(angle)
        new=[]
        for point_index,(x,y) in enumerate(glyph.coordinates):
            xx=(x-cx)*sx; yy=(y-cy)*sy
            xx += shear*yy
            rx=xx*ca-yy*sa+cx+dx
            ry=xx*sa+yy*ca+cy+dy
            rx += (stable(glyph_name+':p'+str(point_index)+'x')-0.5)*34
            ry += (stable(glyph_name+':p'+str(point_index)+'y')-0.5)*28
            new.append((round(rx),round(ry)))
        glyph.coordinates=type(glyph.coordinates)(new)
        glyph.recalcBounds(glyf)
    set_family(font,'Understory Faded Mplus','Understory Faded Mplus Regular','UnderstoryFadedMplus-Regular','Modified for The Understory under the SIL Open Font License 1.1.')
    font_dir.mkdir(parents=True, exist_ok=True)
    font.save(font_dir / "faded.ttf")

def stroke(pen,x1,y1,x2,y2,w):
    w *= 1.8
    dx=x2-x1; dy=y2-y1
    length=math.hypot(dx,dy) or 1
    px=-dy/length*w/2; py=dx/length*w/2
    pen.moveTo((round(x1+px),round(y1+py)))
    pen.lineTo((round(x2+px),round(y2+py)))
    pen.lineTo((round(x2-px),round(y2-py)))
    pen.lineTo((round(x1-px),round(y1-py)))
    pen.closePath()

def diamond(pen,cx,cy,r):
    pen.moveTo((cx,cy+r)); pen.lineTo((cx+r,cy)); pen.lineTo((cx,cy-r)); pen.lineTo((cx-r,cy)); pen.closePath()

def rect(pen,x1,y1,x2,y2):
    pen.moveTo((x1,y1)); pen.lineTo((x2,y1)); pen.lineTo((x2,y2)); pen.lineTo((x1,y2)); pen.closePath()

def draw_cipher_glyph(row,vowel,special=None):
    pen=TTGlyphPen(None)
    # base skeleton by consonant row: angular, non-kana strokes
    if special=='n':
        stroke(pen,160,80,500,650,54); stroke(pen,500,650,590,430,54); stroke(pen,500,650,150,650,54)
    elif row==0:
        stroke(pen,330,80,330,680,54); stroke(pen,160,430,500,430,48)
    elif row==1:
        stroke(pen,210,100,210,640,52); stroke(pen,470,100,470,640,52); stroke(pen,210,610,470,610,48)
    elif row==2:
        stroke(pen,180,110,500,650,50); stroke(pen,500,110,180,650,50)
    elif row==3:
        stroke(pen,340,120,340,690,52); stroke(pen,340,180,170,60,46); stroke(pen,340,180,510,60,46)
    elif row==4:
        stroke(pen,180,610,300,520,48); stroke(pen,300,520,220,420,48); stroke(pen,220,420,500,420,48); stroke(pen,500,420,410,310,48)
    elif row==5:
        stroke(pen,370,80,370,680,54); stroke(pen,370,520,170,600,46); stroke(pen,370,340,180,260,46)
    elif row==6:
        stroke(pen,300,80,300,680,54); stroke(pen,300,530,510,610,46); stroke(pen,300,340,500,250,46)
    elif row==7:
        stroke(pen,330,100,330,680,52); stroke(pen,180,560,500,560,46); stroke(pen,210,300,470,300,46)
    elif row==8:
        stroke(pen,220,90,390,680,52); stroke(pen,390,680,540,520,46); stroke(pen,300,360,510,250,46)
    else:
        # angular ring-like frame
        stroke(pen,200,180,200,580,48); stroke(pen,200,580,480,580,48); stroke(pen,480,580,480,180,48); stroke(pen,480,180,200,180,48)
    # vowel joint: matrix column mark
    if vowel==0: diamond(pen,335,720,64)
    elif vowel==1: rect(pen,510,545,600,635)
    elif vowel==2: stroke(pen,105,650,205,650,42)
    elif vowel==3: diamond(pen,120,360,56)
    else: stroke(pen,535,105,535,225,42)
    glyph=pen.glyph()
    return glyph

HIRAGANA='あいうえおかきくけこさしすせそたちつてとなにぬねのはひふへほまみむめもやゆよらりるれろわをん'
seq=[('あ',0,0),('い',0,1),('う',0,2),('え',0,3),('お',0,4),
     ('か',1,0),('き',1,1),('く',1,2),('け',1,3),('こ',1,4),
     ('さ',2,0),('し',2,1),('す',2,2),('せ',2,3),('そ',2,4),
     ('た',3,0),('ち',3,1),('つ',3,2),('て',3,3),('と',3,4),
     ('な',4,0),('に',4,1),('ぬ',4,2),('ね',4,3),('の',4,4),
     ('は',5,0),('ひ',5,1),('ふ',5,2),('へ',5,3),('ほ',5,4),
     ('ま',6,0),('み',6,1),('む',6,2),('め',6,3),('も',6,4),
     ('や',7,0),('ゆ',7,2),('よ',7,4),
     ('ら',8,0),('り',8,1),('る',8,2),('れ',8,3),('ろ',8,4),
     ('わ',9,0),('を',9,4),('ん',9,-1)]

def make_cipher(font_dir: Path):
    font=copy_font(); glyf=font['glyf']; hmtx=font['hmtx']; cmap=font.getBestCmap()
    missing=[]
    for ch,row,vowel in seq:
        if ord(ch) not in cmap:
            missing.append(ch); continue
        name=cmap[ord(ch)]
        glyf.glyphs[name]=draw_cipher_glyph(row,vowel,'n' if ch=='ん' else None)
        hmtx.metrics[name]=(700,60)
    # reuse rare tail glyphs as the six parts and six marks, then bind them to PUA
    tail=[n for n in font.getGlyphOrder() if n not in ('.notdef',)][-12:]
    pua=[]
    for idx,name in enumerate(tail):
        row=idx%10; vowel=idx%5
        glyf.glyphs[name]=draw_cipher_glyph(row,vowel)
        hmtx.metrics[name]=(700,60)
        code=0xE000+idx
        pua.append(code)
        for table in font['cmap'].tables:
            if table.isUnicode():
                table.cmap[code]=name
    set_family(font,'Understory Cipher','Understory Cipher Regular','UnderstoryCipher-Regular','Original cipher glyph substitution for The Understory under the SIL Open Font License 1.1.')
    print('missing',missing,'hiragana',len(seq),'pua',len(pua))
    # subset to the cipher repertoire plus basic spacing/ascii fallback
    keep=set(map(ord,HIRAGANA)) | set(pua) | {0x20,0x3000}
    opts=subset.Options()
    opts.name_IDs=['*']
    opts.notdef_outline=True
    opts.recalc_bounds=True
    opts.drop_tables+=['vhea','vmtx']
    ss=subset.Subsetter(opts)
    ss.populate(unicodes=sorted(keep))
    ss.subset(font)
    font.cfg[USE_HARFBUZZ_REPACKER] = False
    font_dir.mkdir(parents=True, exist_ok=True)
    font.save(font_dir / "cipher.ttf")

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        '--output-root',
        type=Path,
        default=ASSET_ROOT,
        help='assets/understory相当の出力root。検証時は一時directoryを渡す',
    )
    args = parser.parse_args()
    font_dir = args.output_root / 'font'
    make_faded(font_dir)
    make_cipher(font_dir)
    # body は輪郭を変えず、同梱名だけを揃える。
    font=copy_font()
    set_family(font,'Understory Body Mplus','Understory Body Mplus Regular','UnderstoryBodyMplus-Regular','Bundled unmodified except family metadata for The Understory under the SIL Open Font License 1.1.')
    font_dir.mkdir(parents=True, exist_ok=True)
    font.save(font_dir / 'body.ttf')


if __name__ == '__main__':
    main()
