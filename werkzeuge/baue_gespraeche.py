import glob, os, numpy as np, soundfile, scipy.signal as sig
RATE=16000; random=np.random.default_rng(7); os.makedirs("gespraeche",exist_ok=True)
speakers={}
for path in sorted(glob.glob("sprache/LibriSpeech/dev-clean-2/*/*/*.flac")): speakers.setdefault(path.split("/")[-3],[]).append(path)
names=list(speakers); audio={n:np.concatenate([soundfile.read(p)[0] for p in speakers[n]]) for n in names}
audio={n:a/np.sqrt((a**2).mean()) for n,a in audio.items()}
def room(distance):
    length=int(.4*RATE); tail=random.standard_normal(length)*np.exp(-6.9*np.arange(length)/length); tail/=np.sqrt((tail**2).sum())
    response=tail*distance; response[0]=1; return response
number=0
for difference in (0,6):           # Pegelunterschied zwischen anderer und eigener Stimme in dB
    for own in names:              # jede Stimme einmal als eigene, damit schwierige Stimmen auffallen
        other=random.choice([name for name in names if name!=own])
        rooms={own:room(.7),other:room(.4)}; gains={own:-38,other:-38+difference}
        def piece(name,start,seconds):
            raw=audio[name][int(start*RATE):int((start+seconds)*RATE)]; return sig.fftconvolve(raw,rooms[name])[:len(raw)]*10**(gains[name]/20)
        enroll=piece(own,0,20); parts=[]; truth=[]; position={own:21.,other:1.}; turn=own
        while sum(map(len,parts))<45*RATE:
            seconds=round(random.uniform(1,6),2)
            short=turn==other and random.random()<.6   # kurze Antwort wie „ja“ oder „genau“
            if short:
                seconds=round(random.uniform(.2,.5),2)
                # An einer lauten Stelle beginnen, sonst ist es nur eine Pause
                while np.sqrt((audio[turn][int(position[turn]*RATE):int((position[turn]+seconds)*RATE)]**2).mean())<.8: position[turn]+=.1
            if position[turn]+seconds>len(audio[turn])/RATE: break
            parts.append(piece(turn,position[turn],seconds)); truth.append(np.full(round(seconds*100),1 if turn==own else 3 if short else 2)); position[turn]+=seconds
            gap=round(random.uniform(.1,.6),2); parts.append(np.zeros(int(round(gap*RATE)))); truth.append(np.zeros(round(gap*100),int)); turn=other if turn==own else own
        talk=np.concatenate(parts)
        for label,data in ((f"{number:02d}_lernen",enroll),(f"{number:02d}_gespraech",talk)):
            data=data+random.standard_normal(len(data))*10**(-62/20)
            sig.resample_poly(data,3,1).clip(-1,1).__mul__(32767).astype("<i2").tofile(f"gespraeche/{label}.raw")
        np.concatenate(truth).astype("u1").tofile(f"gespraeche/{number:02d}_wahrheit.raw"); open(f"gespraeche/{number:02d}_info.txt","w").write(f"{difference}"); number+=1
