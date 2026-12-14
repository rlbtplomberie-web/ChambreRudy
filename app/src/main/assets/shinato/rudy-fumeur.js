/* =====================================================================
   Rudy fumeur — commun à tous les endroits où Rudy se promène en fumant
   (rue de Shinato, plage, Vaviel, boulevard, salle de muscu, rue de nuit, bowling,
    Garrett Parc, Mitsuda, Rembourg, Miria City, Village Fleuri, Orleville)

   - COURSE : joystick poussé à fond à gauche ou à droite -> Rudy court
     (planche de course, 6 images). S'il a une clope, il la jette d'abord.
   - FUMÉE  : la fumée n'est plus dessinée dans les images ; elle est faite
     ici, en direct, au bout de la cigarette (et quand il souffle).
   Léger : une seule petite image de fumée préparée une fois, quelques
   particules, un petit canvas qui suit Rudy et disparaît quand il n'y a rien.
   ===================================================================== */
(function(){
  if(window.RudyFumeur) return;
  var M='/assets/shinato/m/';
  var COURT=[0,1,2,3,4,5].map(function(i){ return M+'rudy_court_'+i+'.webp'; });
  COURT.forEach(function(s){ var i=new Image(); i.decoding='async'; i.src=s; });   // préchargées : pas d'attente au premier sprint

  // bout de la cigarette (pixels de l'image 560 × 800) pour chaque image où il l'a
  var BOUT={"d67e7594cc42e870":[376,217],"03ece0389ddde297":[374,216],"b151e5b2b7a95417":[380,217],"9b0eb765d4393a26":[385,219],
            "d754aefb2c136d92":[386,215],"25ffc9231580075c":[392,214],"7ffc91a79091a2b6":[345,206],"43eb2067b32c9926":[395,224],
            "8108a6212954d8a4":[414,301],"c641f840c39566aa":[376,209],"305939c97e25c315":[379,211],"f9d3aa2a9eb1e230":[443,328]};
  // l'image où il lève la tête et souffle sa fumée : la bouche
  var SOUFFLE={"fa8228dd48637425":[327,190]};

  // ---------- course ----------
  var shift=false;
  addEventListener('keydown',function(e){ if(e.key==='Shift') shift=true; });
  addEventListener('keyup',function(e){ if(e.key==='Shift') shift=false; });
  addEventListener('blur',function(){ shift=false; });
  // stick : l'élément qui bouge sous le doigt ; joy : le rond ; k : jusqu'où le stick peut aller (part du rayon)
  function fort(stick,joy,k){
    if(shift) return true;
    if(!stick||!joy) return false;
    var m=/translate\(\s*(-?[\d.]+)px/.exec(stick.style.transform||''); if(!m) return false;
    var R=joy.getBoundingClientRect().width/2; if(!R) return false;
    return Math.abs(+m[1])>=R*(k||0.62)*0.8;            // poussé « bien » à gauche ou à droite
  }

  // ---------- fumée ----------
  var PUFF=null;
  (function(){ var c=document.createElement('canvas'); c.width=c.height=64; var g=c.getContext('2d');
    var r=g.createRadialGradient(32,32,0,32,32,32);
    r.addColorStop(0,'rgba(228,228,236,0.9)'); r.addColorStop(0.35,'rgba(214,216,226,0.5)'); r.addColorStop(0.7,'rgba(205,207,218,0.16)'); r.addColorStop(1,'rgba(200,202,214,0)');
    g.fillStyle=r; g.fillRect(0,0,64,64);
    PUFF=c;                                                      // en attendant la vraie image
    if(c.toBlob) c.toBlob(function(b){ if(!b) return; var i=new Image(); i.onload=function(){ PUFF=i; }; i.src=URL.createObjectURL(b); });
  })();
  function cle(src){ var m=/([0-9a-f]{16})\.webp/.exec(src||''); return m?m[1]:''; }
  function sensDe(n){ var s=1; for(var i=0;n&&i<3&&n!==document.body;n=n.parentElement,i++){
      var t=getComputedStyle(n).transform; if(t&&t!=='none'){ var a=parseFloat(t.slice(t.indexOf('(')+1)); if(a<0) s=-s; } } return s; }

  // img : l'image de Rudy ; hote : l'élément à côté duquel on pose la fumée (par défaut l'image elle-même)
  function fumee(img,hote){
    hote=hote||img; if(!img||!hote||!hote.parentNode) return;
    var cv=document.createElement('canvas');
    cv.style.cssText='position:absolute;left:0;top:0;pointer-events:none;display:none';
    var zi=getComputedStyle(hote).zIndex; if(zi&&zi!=='auto') cv.style.zIndex=zi;
    hote.parentNode.insertBefore(cv,hote.nextSibling);
    var g=cv.getContext('2d'), P=[], acc=0, avant=0, dernier='', cw=0, ch=0, vu=false, ecr=1;
    function nouvelle(x,y,h,s,fort){
      if(fort) P.push({x:x+(Math.random()-.5)*h*.01, y:y, vx:s*h*(.05+Math.random()*.07)+(Math.random()-.5)*h*.06, vy:-h*(.13+Math.random()*.12),
              t:0, vie:1.4+Math.random()*.9, r0:h*.010, r1:h*(.045+Math.random()*.035), a:.15+Math.random()*.06, ph:Math.random()*6.3, on:h*.012});
      else P.push({x:x+(Math.random()-.5)*h*.003, y:y, vx:(Math.random()-.5)*h*.018+s*h*.004, vy:-h*(.075+Math.random()*.045),
              t:0, vie:1.8+Math.random()*.9, r0:h*.004, r1:h*(.022+Math.random()*.018), a:.13+Math.random()*.06, ph:Math.random()*6.3, on:h*.010});
    }
    function boucle(t){
      requestAnimationFrame(boucle);
      var dt=avant?Math.min(.05,(t-avant)/1000):0; avant=t;
      var c0=cle(img.getAttribute('src'));
      if(!P.length&&!BOUT[c0]&&!SOUFFLE[c0]){ dernier=c0; acc=0; if(vu){ cv.style.display='none'; vu=false; } return; }   // pas de clope : rien à calculer
      var r=img.getBoundingClientRect(), visible=r.width>2&&r.height>2&&getComputedStyle(img).visibility!=='hidden';
      if(!visible&&!P.length){ if(vu){ cv.style.display='none'; vu=false; } return; }
      var ref=cv.offsetParent||hote.parentNode, pr=ref.getBoundingClientRect(), k=(ref.offsetWidth?pr.width/ref.offsetWidth:1)||1;
      var bx=(r.left-pr.left)/k, by=(r.top-pr.top)/k, bw=r.width/k, bh=r.height/k;
      if(visible){
        var c=cle(img.getAttribute('src')), s=sensDe(img), b=BOUT[c], so=SOUFFLE[c];
        if(b){ acc+=dt; var u=b[0]/560, v=b[1]/800; if(s<0) u=1-u;
          while(acc>0.045){ acc-=0.045; nouvelle(bx+u*bw,by+v*bh,bh,s,false); } }
        else acc=0;
        if(so&&c!==dernier){ var u2=so[0]/560, v2=so[1]/800; if(s<0) u2=1-u2;
          for(var n=0;n<22;n++) nouvelle(bx+u2*bw,by+v2*bh,bh,s,true); }
        dernier=c;
      }
      for(var i=P.length-1;i>=0;i--){ var p=P[i]; p.t+=dt; if(p.t>=p.vie){ P.splice(i,1); continue; }
        p.x+=p.vx*dt; p.y+=p.vy*dt; p.vx*=0.985; p.vy*=0.992; }
      if(!P.length){ if(vu){ cv.style.display='none'; vu=false; } return; }
      // le petit canvas : au-dessus de la tête de Rudy, assez grand pour la fumée qui monte
      var W=Math.round(bh*1.7), H=Math.round(bh*1.1), L=bx+bw/2-W/2, T=by-H*0.55;
      var e=Math.min(2,window.devicePixelRatio||1)*0.75;
      if(Math.abs(W-cw)>2||Math.abs(H-ch)>2||e!==ecr){ cw=W; ch=H; ecr=e; cv.width=Math.max(1,Math.round(W*e)); cv.height=Math.max(1,Math.round(H*e)); cv.style.width=W+'px'; cv.style.height=H+'px'; }
      cv.style.left=L+'px'; cv.style.top=T+'px';
      if(!vu){ cv.style.display='block'; vu=true; }
      g.setTransform(ecr,0,0,ecr,0,0); g.clearRect(0,0,cw,ch);
      for(var j=0;j<P.length;j++){ var q=P[j], z=q.t/q.vie, rr=q.r0+(q.r1-q.r0)*Math.sqrt(z);
        g.globalAlpha=q.a*(z<0.12?z/0.12:1-(z-0.12)/0.88);
        var ox=Math.sin(q.ph+q.t*2.2)*q.on*z;                       // la fumée ondule en montant
        g.drawImage(PUFF,q.x+ox-L-rr,q.y-T-rr,rr*2,rr*2); }
      g.globalAlpha=1;
    }
    requestAnimationFrame(boucle);
  }

  // pour les endroits où Rudy est dessiné dans un canvas (Garrett Parc, Miria City) :
  // une image invisible suit Rudy à l'écran, et la fumée se pose dessus.
  // place(ctx, img, x, y, l, h) : à appeler juste après ctx.drawImage(img, x, y, l, h)
  function fantome(){
    var gh=document.createElement('img'); gh.alt='';
    gh.style.cssText='position:fixed;left:0;top:0;width:1px;height:1px;opacity:0;pointer-events:none;z-index:2;visibility:hidden';
    var pret=false, dernier=0, src='';
    function monte(){ if(pret||!document.body) return; document.body.appendChild(gh); fumee(gh); pret=true;
      (function verif(){ requestAnimationFrame(verif); if(performance.now()-dernier>120&&gh.style.visibility!=='hidden') gh.style.visibility='hidden'; })(); }
    return { place:function(ctx,img,x,y,l,h){
      monte(); if(!img||!ctx||!ctx.getTransform) return;
      var m=ctx.getTransform(), cv=ctx.canvas, r=cv.getBoundingClientRect(), kx=r.width/cv.width, ky=r.height/cv.height;
      var x0=(m.a*x+m.c*y+m.e), x1=(m.a*(x+l)+m.c*y+m.e), y0=(m.b*x+m.d*y+m.f), y1=(m.b*x+m.d*(y+h)+m.f);
      var L=r.left+Math.min(x0,x1)*kx, T=r.top+Math.min(y0,y1)*ky, W=Math.abs(x1-x0)*kx, H=Math.abs(y1-y0)*ky;
      if(img.src!==src){ src=img.src; gh.src=src; }
      gh.style.left=L+'px'; gh.style.top=T+'px'; gh.style.width=W+'px'; gh.style.height=H+'px';
      gh.style.transform='scaleX('+(m.a<0?-1:1)+')';
      if(gh.style.visibility!=='visible') gh.style.visibility='visible';
      dernier=performance.now();
    } };
  }

  window.RudyFumeur={COURT:COURT, VIT:2.3, PAS:0.33, fort:fort, fumee:fumee, fantome:fantome};
})();
