"""Fernseher, der fast ohne Pause redet (viele Stimmen, dazu Musik), und jemand, der ab und zu dazwischen spricht.

Aufruf wie baue_gespraeche.py, schreibt nach ausgabe/fernsehen. Wahrheit: 1 eigene Stimme, 2 nur Fernseher, 0 Stille.
"""
import glob, os, numpy as np, soundfile, scipy.signal as sig
RATE=16000; random=np.random.default_rng(11); os.makedirs("fernsehen",exist_ok=True)
speakers={}
for path in sorted(glob.glob("sprache/LibriSpeech/dev-clean-2/*/*/*.flac")): speakers.setdefault(path.split("/")[-3],[]).append(path)
names=list(speakers); audio={name:np.concatenate([soundfile.read(path)[0] for path in speakers[name]]) for name in names}
audio={name:a/np.sqrt((a**2).mean()) for name,a in audio.items()}
def room(distance):
    length=int(.4*RATE); tail=random.standard_normal(length)*np.exp(-6.9*np.arange(length)/length); tail/=np.sqrt((tail**2).sum())
    response=tail*distance; response[0]=1; return response
def television(seconds,own):
    parts=[]; choices=[name for name in names if name!=own]
    while sum(map(len,parts))<seconds*RATE:
        name=random.choice(choices); length=int(random.uniform(2,7)*RATE); start=random.integers(0,len(audio[name])-length)
        parts.append(audio[name][start:start+length]); parts.append(np.zeros(int(random.uniform(0,.15)*RATE)))
    talk=np.concatenate(parts)[:seconds*RATE]
    time=np.arange(len(talk))/RATE                       # leise Musik: wechselnde Akkorde
    music=sum(np.sin(2*np.pi*base*2**(np.floor(time/2)%4*3/12)*time) for base in (220,277,330))
    return sig.fftconvolve(talk+music/np.sqrt((music**2).mean())*10**(-18/20),room(.8))[:len(talk)]
number=0
for louder in (3,10):                                    # so viel dB ist die eigene Stimme am Handy lauter als der Fernseher
    for own in names[::2]:
        level=-38-louder; lead=3; length=60
        mix=np.concatenate([np.zeros(lead*RATE),television(length,own)*10**(level/20)])
        truth=np.concatenate([np.zeros(lead*100),np.full(length*100,2)]).astype("u1"); response=room(.6); position=22.; time=lead+18.
        while time<lead+length-5:
            seconds=round(random.uniform(1.5,4),2); raw=audio[own][int(position*RATE):int((position+seconds)*RATE)]
            if len(raw)<seconds*RATE-1: break
            first=int(time*RATE); mix[first:first+len(raw)]+=sig.fftconvolve(raw,response)[:len(raw)]*10**(-38/20)
            truth[int(time*100):int((time+seconds)*100)]=1; position+=seconds; time+=seconds+round(random.uniform(3,6),2)
        enroll=sig.fftconvolve(audio[own][:20*RATE],response)[:20*RATE]*10**(-38/20)
        for label,data in ((f"{number:02d}_lernen",enroll),(f"{number:02d}_gespraech",mix)):
            data=data+random.standard_normal(len(data))*10**(-70/20)
            sig.resample_poly(data,3,1).clip(-1,1).__mul__(32767).astype("<i2").tofile(f"fernsehen/{label}.raw")
        truth.tofile(f"fernsehen/{number:02d}_wahrheit.raw"); open(f"fernsehen/{number:02d}_info.txt","w").write(f"{louder}"); number+=1
print(number)
