"""Trois petites musiques originales, entièrement synthétisées."""
import numpy as np, wave, subprocess, re
def ecrire(nom,x):
    with wave.open(nom,'wb') as w: w.setnchannels(1);w.setsampwidth(2);w.setframerate(SR);w.writeframes((x*32767).astype('<i2').tobytes())
SR=48000
def note(m): return 440*2**((m-69)/12)
def lame(f,d,v,mode):
    t=np.arange(int(SR*d))/SR
    if mode=='vibra':   s=np.sin(2*np.pi*f*t)*np.exp(-t*2.2)+.35*np.sin(2*np.pi*4*f*t)*np.exp(-t*9)+.12*np.sin(2*np.pi*2*f*t)*np.exp(-t*4)
    elif mode=='kalimba': s=np.sin(2*np.pi*f*t)*np.exp(-t*4)+.25*np.sin(2*np.pi*5.4*f*t)*np.exp(-t*22)+.2*np.sin(2*np.pi*2*f*t)*np.exp(-t*7)
    else: s=sum(np.sin(2*np.pi*f*k*np.sqrt(1+.0003*k*k)*t)*np.exp(-t*(1.6+k*1.1))/k**1.25 for k in range(1,9))  # guitare
    s*=np.minimum(1,t/.004)*np.minimum(1,(d-t)/.05); return v*s
def nappe(ms,d,v):
    t=np.arange(int(SR*d))/SR; e=np.sin(np.pi*np.minimum(1,t/d))**1.3
    return v*e*sum(np.sin(2*np.pi*note(m)*t+i)+.6*np.sin(2*np.pi*note(m)*1.003*t+2*i) for i,m in enumerate(ms))/len(ms)
def salle(x):
    r=np.random.default_rng(3); n=int(SR*1.1); t=np.arange(n)/SR
    h=r.normal(size=n)*np.exp(-t*6); h=np.convolve(h,np.ones(12)/12,'same'); h/=np.sqrt((h**2).sum())
    N=len(x)+n; y=np.fft.irfft(np.fft.rfft(x,N)*np.fft.rfft(h,N),N)[:len(x)]; return x+.22*y
def composer(nom,notes,mode,pad,duree):
    x=np.zeros(int(SR*duree))
    for t0,m,v in notes:
        s=lame(note(m),min(2.2,duree-t0),v,mode); i=int(t0*SR); x[i:i+len(s)]+=s[:len(x)-i]
    p=nappe(pad,duree,.22); x[:len(p)]+=p
    x=salle(x); k=int(.5*SR); x[-k:]*=np.linspace(1,0,k)**1.5; x/=abs(x).max()*1.2
    ecrire(nom+'.wav',x)
    o=subprocess.run(['ffmpeg','-hide_banner','-nostats','-i',nom+'.wav','-af','apad=pad_dur=1,ebur128','-f','null','-'],capture_output=True,text=True).stderr
    g=-19-float(re.findall(r'I:\s+(-?[\d.]+)',o)[-1])  # un peu plus douce que la voix (-16)
    f=f'volume={g:.1f}dB,alimiter=limit=0.8:level=false'
    subprocess.run(['ffmpeg','-y','-loglevel','error','-i',nom+'.wav','-af',f,'-ac','1','-c:a','libopus','-b:a','64k',nom+'.ogg'],check=True)
    subprocess.run(['ffmpeg','-y','-loglevel','error','-i',nom+'.wav','-af',f,'-ac','1','-b:a','128k',nom+'.mp3'],check=True)
    print(nom,round(g,1),duree)
# 1. Vibraphone : quatre notes qui montent, comme un rideau qui s'ouvre
composer('musique-1-vibraphone',[(0,67,.8),(.2,71,.8),(.4,74,.85),(.72,79,1),(.74,71,.4)],'vibra',[55,62,67],2.7)
# 2. Kalimba : petit pas de promenade
composer('musique-2-kalimba',[(0,72,.8),(.18,76,.7),(.36,79,.8),(.54,76,.6),(.72,81,.9),(1.08,84,1),(1.1,72,.5)],'kalimba',[48,60,67],2.6)
# 3. Guitare : deux accords de route
composer('musique-3-guitare',[(0,50,.7),(.03,57,.6),(.06,62,.6),(.09,66,.6),(.5,69,.8),(.75,71,.7),(1.0,74,1),(1.02,62,.5),(1.04,57,.5)],'guitare',[50,57],2.8)
