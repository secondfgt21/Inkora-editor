/* Local raster operations. Pixel coordinates are always in source resolution. */
function makeCleaner(){
  // Flood the dominant paper colour. A second exterior flood separates enclosed
  // ink islands from the outline, its shadows and the art outside the bubble.
  function bubble(ctx, px, py, tolerance=34) {
    const W=ctx.canvas.width,H=ctx.canvas.height;
    const r=Math.min(1250,Math.max(480,Math.round(W*.76)));
    const x=Math.max(0,Math.floor(px-r)), y=Math.max(0,Math.floor(py-r));
    const w=Math.min(W-x,2*r),h=Math.min(H-y,2*r),n=w*h;
    const image=ctx.getImageData(x,y,w,h), d=image.data;
    const a=Math.round(px-x), b=Math.round(py-y);
    const bins=new Map(), radius=Math.min(36,Math.max(10,Math.floor(W/47)));
    for(let j=Math.max(0,b-radius);j<=Math.min(h-1,b+radius);j++)
    for(let i=Math.max(0,a-radius);i<=Math.min(w-1,a+radius);i++){
      const p=j*w+i,k=p*4;
      if(d[k+3]<155) continue;
      const key=(d[k]>>4)*256+(d[k+1]>>4)*16+(d[k+2]>>4);
      let t=bins.get(key);if(!t){t={score:0,dist:Infinity,far:-1};bins.set(key,t)}
      let dist=(i-a)**2+(j-b)**2;
      t.score+=1/(1+dist/(radius*radius));
      if(dist<t.dist){t.dist=dist;t.p=p}
      if(dist>t.far){t.far=dist;t.outer=p}
    }
    const colors=[...bins.values()].sort((a,b)=>b.score-a.score);
    const state=new Uint8Array(n), queue=new Int32Array(n);
    // Letter counters (e.g. O) can be the closest white island. Test a
    // second point in the same colour bin before moving to another colour.
    for(const col of colors.slice(0,4).flatMap(t=>t.p===t.outer?[t]:[t,{p:t.outer}])){
      const seed=col.p,k=seed*4,red=d[k],gr=d[k+1],bl=d[k+2];
      state.fill(0);let head=0,tail=0,L=w,R=0,T=h,B=0,leak=false;
      function visit(p){
        if(state[p])return;
        const off=p*4;state[p]=2;
        if(d[off+3]>150&&Math.max(Math.abs(d[off]-red),Math.abs(d[off+1]-gr),Math.abs(d[off+2]-bl))<=tolerance){
          state[p]=1;queue[tail++]=p;
        }
      }
      visit(seed);
      while(head<tail){
        const p=queue[head++],i=p%w,j=Math.floor(p/w);
        if(i<1||j<1||i>=w-1||j>=h-1){leak=true;break}
        L=Math.min(L,i);R=Math.max(R,i);T=Math.min(T,j);B=Math.max(B,j);
        visit(p-1);visit(p+1);visit(p-w);visit(p+w)
      }
      if(leak||R-L<21||B-T<18||tail<350||tail<.23*(R-L)*(B-T)||tail>2500000)continue;
      const fill=tail;head=tail=0;
      function exterior(p){if(state[p]!==1&&state[p]!==3){state[p]=3;queue[tail++]=p}}
      for(let i=L-1;i<=R+1;i++){exterior((T-1)*w+i);exterior((B+1)*w+i)}
      for(let j=T;j<=B;j++){exterior(j*w+L-1);exterior(j*w+R+1)}
      while(head<tail){
        const p=queue[head++],i=p%w,j=Math.floor(p/w);
        if(i>L-1)exterior(p-1);if(i<R+1)exterior(p+1);
        if(j>T-1)exterior(p-w);if(j<B+1)exterior(p+w);
      }
      if(a<0||b<0||a>=w||b>=h||state[b*w+a]===3)continue;
      let cx=0,cy=0,count=0,sw=0,sh=0,holes=[];
      let rows=new Int32Array(h),cols=new Int32Array(w);
      for(let j=T;j<=B;j++)for(let i=L;i<=R;i++){
        const p=j*w+i;
        if(state[p]===3)continue;
        cx+=i;cy+=j;count++;sw=Math.max(sw,++rows[j]);sh=Math.max(sh,++cols[i]);
        if(state[p]!==1)holes.push(p)
      }
      if(fill<count*.42||count<.34*(R-L)*(B-T)||count>W*H*.85)continue;
      cx/=count;cy/=count;
      // Use the central rows and columns for the optical centre. This trims
      // the influence of a long narrow tail without cutting it off.
      let tx=0,ty=0,nx=0,ny=0;
      for(let j=T;j<=B;j++)if(rows[j]>=sw*.68){ty+=j;ny++}
      for(let i=L;i<=R;i++)if(cols[i]>=sh*.68){tx+=i;nx++}
      if(nx>sw*.33&&ny>sh*.33){cx=tx/nx;cy=ty/ny}
      if(Math.abs(cx-a)>sw*.63||Math.abs(cy-b)>sh*.63)continue;
      // Slightly extend into the anti-aliased fringe, never outside the fill.
      for(const p of holes){
        for(const q of [p,p-1,p+1,p-w,p+w,p-w-1,p-w+1,p+w-1,p+w+1]){
          if(state[q]===3)continue;
          const o=q*4;d[o]=red;d[o+1]=gr;d[o+2]=bl;d[o+3]=d[k+3]
        }
      }
      return {x:cx+x,y:cy+y,w:sw,h:sh,color:[red,gr,bl],pixels:holes.length,
        contains:(u,v)=>{let i=Math.round(u-x),j=Math.round(v-y);return i>=L&&i<=R&&j>=T&&j<=B&&state[j*w+i]!==3},
        inkMask(emit){
          const bits=new Uint8Array(n);
          for(const p of holes)for(const q of [p,p-1,p+1,p-w,p+w,p-w-1,p-w+1,p+w-1,p+w+1])
            if(state[q]!==3)bits[q]=1;
          emit(x,y,w,h,bits)
        },
        apply(){ctx.putImageData(image,x,y,L,T,R-L+1,B-T+1)}
      }
    }
    return null
  }

  // Sliding-window max/min separable morphology, O(w*h), independent of radius.
  function extrema(src,w,h,r,max){
    let out=new Float32Array(w*h),tmp=new Float32Array(w*h),q=new Int32Array(Math.max(w,h));
    function pass(from,to,a,b,step,stride){
      for(let j=0;j<b;j++){
        const s=j*stride;let head=0,tail=0,t=0;
        for(let i=0;i<a;i++){
          while(t<Math.min(a,i+r+1)){
            const val=from[s+t*step];
            while(tail>head&&(max?from[s+q[tail-1]*step]<=val:from[s+q[tail-1]*step]>=val))tail--;
            q[tail++]=t++
          }
          while(q[head]<i-r)head++;
          to[s+i*step]=from[s+q[head]*step]
        }
      }
    }
    pass(src,tmp,w,h,1,w);pass(tmp,out,h,w,w,1);return out
  }
  // The known ring is the only source of colour information. Fill a front
  // with coherent translated exemplars, reserving diffusion for flat patches.
  function textureFill(d,w,h,hole,light,order,count,guide,method){
    const n=w*h,filled=new Uint8Array(n),flow=new Int32Array(n),valid=new Uint8Array(n);
    const integral=new Int32Array((w+1)*(h+1)),stride=w+1;
    for(let y=0;y<h;y++){
      let row=0;
      for(let x=0;x<w;x++){
        let p=y*w+x,k=(y+1)*stride+x+1;
        row+=hole[p]?1:0;
        integral[k]=integral[k-stride]+row;
        if(hole[p])light[p]=0
      }
    }
    const half=count>110000?8:count>35000?6:4;
    const rad=half+6, span=2*rad+1;
    if(span>=w||span>=h)return;
    let donors=[];
    for(let y=rad;y<h-rad;y++)for(let x=rad;x<w-rad;x++){
      let p=y*w+x,t=(y-rad)*stride+x-rad;
      if(integral[t]+integral[t+span*stride+span]===integral[t+span]+integral[t+span*stride]){
        valid[p]=1;donors.push(p)
      }
    }
    if(!donors.length)return;
    const scratch=new Int32Array(span*span),weight=new Float32Array(span*span);
    const shortlist=18,sc=new Float64Array(shortlist),candidates=new Int32Array(shortlist);
    const visited=new Int32Array(n);
    let seed=6589;
    const rand=()=>{seed=(Math.imul(seed,1664525)+1013904223)>>>0;return seed/4294967296};
    let center,X,Y,pts,fastN,pass=0,top,limit,indices=new Int32Array(36),targetMean;
    function inspect(q){
      if(!valid[q]||visited[q]===pass)return;
      visited[q]=pass;
      const dx=q%w-X,dy=Math.floor(q/w)-Y;
      let sum=0,sq=0;
      for(let j=0;j<fastN;j++){
        let off=indices[j],v=light[center+off]-light[q+off];
        sum+=v;sq+=v*v
      }
      const score=(sq-.89*sum*sum/fastN)/fastN+.0018*(dx*dx+dy*dy);
      if(score>=limit)return;
      let k=shortlist-1;
      while(k>0&&score<sc[k-1]){sc[k]=sc[k-1];candidates[k]=candidates[k-1];k--}
      sc[k]=score;candidates[k]=q;limit=sc[shortlist-1]
    }
    // Overlap samples beside the new patch have more weight than older copies.
    for(let z=0;z<count;z++){
      center=order[z];if(filled[center])continue;
      X=center%w;Y=Math.floor(center/w);
      pts=0;let lo=256,hi=-1,total=0,ws=0;
      let votes=new Map();
      for(let j=Math.max(-rad,-Y);j<=Math.min(rad,h-Y-1);j++)
      for(let i=Math.max(-rad,-X);i<=Math.min(rad,w-X-1);i++){
        let off=j*w+i,p=center+off;
        if(hole[p]&&!filled[p])continue;
        let wt=(hole[p]?.50:1)*(1.45-.8*Math.max(Math.abs(i),Math.abs(j))/rad);
        scratch[pts]=off;weight[pts++]=wt;total+=light[p]*wt;ws+=wt;
        lo=Math.min(lo,light[p]);hi=Math.max(hi,light[p]);
        if(flow[p])votes.set(flow[p],(votes.get(flow[p])||0)+1)
      }
      targetMean=total/ws;
      let best=-1,bias=[0,0,0],cost=Infinity;
      if(pts>5&&hi-lo>=(method==='texture'?2:10)){
        pass++;sc.fill(Infinity);limit=Infinity;fastN=Math.min(indices.length,pts);
        for(let j=0;j<fastN;j++)indices[j]=scratch[Math.floor((j+.15+.7*rand())*pts/fastN)];
        for(let shift of votes.keys()){
          const q=center+shift;inspect(q);
          for(let yy=-1;yy<=1;yy++)for(let xx=-1;xx<=1;xx++)inspect(q+xx+yy*w)
        }
        // Dense local search preserves the phase of screen dots. Larger
        // selections use a seeded sparse search with neighbourhood refinement.
        const radius=count<24000?44:count<90000?31:19;
        const step=count<35000?1:count<120000?2:3;
        for(let y=Math.max(rad,Y-radius);y<=Math.min(h-rad-1,Y+radius);y+=step)
          for(let x=Math.max(rad,X-radius);x<=Math.min(w-rad-1,X+radius);x+=step)inspect(y*w+x);
        let rounds=count>65000?130:440;
        for(let k=0;k<rounds;k++)inspect(donors[Math.floor(rand()*donors.length)]);
        const seeds=candidates.slice(0,6);
        for(let q of seeds)if(q)for(let j=-2;j<=2;j++)for(let i=-2;i<=2;i++)inspect(q+j*w+i);
        for(let k=0;k<shortlist&&Number.isFinite(sc[k]);k++){
          let q=candidates[k],sum=0,err=0,dr=0,dg=0,db=0;
          for(let j=0;j<pts;j++){
            let a=center+scratch[j],b=q+scratch[j],wt=weight[j],dl=light[a]-light[b];
            sum+=dl*wt;err+=dl*dl*wt;
            dr+=(d[a*4]-d[b*4])*wt;dg+=(d[a*4+1]-d[b*4+1])*wt;db+=(d[a*4+2]-d[b*4+2])*wt
          }
          dr/=ws;dg/=ws;db/=ws;sum/=ws;
          let dx=q%w-X,dy=Math.floor(q/w)-Y,consensus=(votes.get(q-center)||0)/pts;
          let score=(err/ws-.98*sum*sum+.025*(dr*dr+dg*dg+db*db)+.0012*(dx*dx+dy*dy))*(1-.48*consensus);
          if(score<cost){cost=score;best=q;bias=[dr,dg,db]}
        }
      }
      const transfer=best>=0?best-center:0;
      const mix=method==='texture'?1:Math.min(1,Math.max(0,(hi-lo-9)/14));
      for(let j=Math.max(-half,-Y);j<=Math.min(half,h-Y-1);j++)
      for(let i=Math.max(-half,-X);i<=Math.min(half,w-X-1);i++){
        let p=center+j*w+i;if(!hole[p]||filled[p])continue;
        let idx=p*4,from=(p+transfer)*4;
        if(transfer){
          for(let k=0;k<3;k++){
            let v=d[from+k]+Math.min(36,Math.max(-36,bias[k]))*.93;
            d[idx+k]=v*mix+(1-mix)*guide[idx+k]
          }
          d[idx+3]=d[from+3];flow[p]=transfer
        }
        filled[p]=1;light[p]=.299*d[idx]+.587*d[idx+1]+.114*d[idx+2]
      }
    }
    // Reconcile seams in overlapping patches. The original pixels carry
    // higher confidence than predictions. Source patches are always unmasked.
    if(count>130000||!count)return;
    const spacing=count>48000?6:3;
    const ptsList=[];
    for(let i=0;i<count;i++){
      const p=order[i];
      if((p%w)%spacing===0&&Math.floor(p/w)%spacing===0)ptsList.push(p)
    }
    const sumRGB=new Float32Array(n*4),trials=new Int32Array(64);
    for(let iter=0;iter<2;iter++){
      sumRGB.fill(0);
      for(let center of ptsList){
        const x=center%w,y=Math.floor(center/w);
        const r=half+3;
        if(x<r||y<r||x+r>=w||y+r>=h)continue;
        let t=0,wt=0,slots=0,best=Infinity,bq=0,br=0,bg=0,bb=0;
        pass++;
        for(let j=-r;j<=r;j++)for(let i=-r;i<=r;i++){
          let k=j*w+i,p=center+k;
          if(flow[p]&&slots<trials.length){
            let q=center+flow[p];
            if(valid[q]&&visited[q]!==pass){visited[q]=pass;trials[slots++]=q}
          }
          if((i+j)%2)continue;
          let a=hole[p]?(iter?.44:.23):1;
          scratch[t]=k;weight[t++]=a;wt+=a
        }
        if(slots===0)continue;
        for(let k=0;k<slots;k++){
          let shift=trials[k]-center;
          for(let j=-1;j<=1;j++)for(let i=-1;i<=1;i++){
            let q=center+shift+j*w+i;
            if(!valid[q])continue;
            let dr=0,dg=0,db=0,sd=0,sq=0;
            for(let a=0;a<t;a++){
              let p1=center+scratch[a],p2=q+scratch[a],v=light[p1]-light[p2],b=weight[a];
              sd+=b*v;sq+=b*v*v;
              dr+=b*(d[p1*4]-d[p2*4]);dg+=b*(d[p1*4+1]-d[p2*4+1]);db+=b*(d[p1*4+2]-d[p2*4+2])
            }
            sd/=wt;dr/=wt;dg/=wt;db/=wt;
            let cost=sq/wt-.96*sd*sd+.02*(dr*dr+dg*dg+db*db);
            if(cost<best){best=cost;bq=q;br=dr;bg=dg;bb=db}
          }
        }
        if(!bq)continue;
        flow[center]=bq-center;
        const norm=1/Math.pow(36+best,.9);
        for(let j=-r;j<=r;j++)for(let i=-r;i<=r;i++){
          let p=center+i+j*w;if(!hole[p])continue;
          let k=p*4,a=(bq+i+j*w)*4,g=norm*(r+1-Math.abs(i))*(r+1-Math.abs(j));
          sumRGB[k]+=(d[a]+br*.86)*g;sumRGB[k+1]+=(d[a+1]+bg*.86)*g;sumRGB[k+2]+=(d[a+2]+bb*.86)*g;sumRGB[k+3]+=g
        }
      }
      for(let i=0;i<count;i++){
        const p=order[i],k=p*4,alpha=sumRGB[k+3];
        if(alpha<=0)continue;
        let blend=method==='texture'?.5:.8;
        for(let j=0;j<3;j++)d[k+j]=d[k+j]*(1-blend)+blend*sumRGB[k+j]/alpha;
        light[p]=.299*d[k]+.587*d[k+1]+.114*d[k+2]
      }
    }
  }

  // A closed outline and its interior form one mask, even when the text
  // and outline have opposite luminances. Keep all pixels outside the ROI.
  function outlineMask(body,light,w,h,threshold,dark,seal){
    const n=w*h,edge=new Uint8Array(n),exterior=new Uint8Array(n),q=new Int32Array(n);
    for(let p=0;p<n;p++)if(body[p]&&(dark?light[p]<=threshold:light[p]>=255-threshold))edge[p]=1;
    const closed=extrema(extrema(edge,w,h,seal,true),w,h,seal,false);
    let i=0,j=0;
    function add(p){if(!exterior[p]&&!closed[p]){exterior[p]=1;q[j++]=p}}
    for(let p=0;p<n;p++)if(!body[p]||p%w===0||p%w===w-1||p<w||p>=n-w)add(p);
    while(i<j){
      let p=q[i++];if(p%w>0)add(p-1);if(p%w<w-1)add(p+1);
      if(p>=w)add(p-w);if(p<n-w)add(p+w)
    }
    for(let p=0;p<n;p++)edge[p]=body[p]&&!exterior[p]?1:0;
    return edge
  }

  // Mask-aware pyramid. Average known samples only, then solve Laplace's
  // equation from the coarsest scale back to the original pixel grid.
  // This carries long gradients across wide words without radial streaks.
  function harmonic(d,hole,w,h,indices,count){
    const a=Math.ceil(w/2),b=Math.ceil(h/2);
    if(Math.min(a,b)>1&&count>3){
      const low=new Float32Array(4*a*b),missing=new Uint8Array(a*b),list=new Int32Array(a*b);
      let len=0;
      for(let y=0;y<h;y+=2)for(let x=0;x<w;x+=2){
        const p=y*w+x,q=(y>>1)*a+(x>>1);let n=0;
        for(let j=0;j<2&&j+y<h;j++)for(let i=0;i<2&&x+i<w;i++){
          const t=p+j*w+i;if(hole[t])continue;
          for(let k=0;k<4;k++)low[q*4+k]+=d[t*4+k];n++
        }
        if(n){for(let k=0;k<4;k++)low[q*4+k]/=n}
        else{missing[q]=1;list[len++]=q}
      }
      if(len)harmonic(low,missing,a,b,list,len);
      for(let i=0;i<count;i++){
        const p=indices[i],x=p%w,y=p/w|0,u=x>>1,v=y>>1;
        const dx=x%2?(u<a-1?1:0):(u>0?-1:0),dy=y%2?(v<b-1?a:0):(v>0?-a:0);
        const q=v*a+u;
        for(let k=0;k<4;k++)d[4*p+k]=(9*low[4*q+k]+3*low[4*(q+dx)+k]+3*low[4*(q+dy)+k]+low[4*(q+dx+dy)+k])/16
      }
    }
    const cycles=count<1000?34:count<30000?18:10;
    for(let sweep=0;sweep<cycles;sweep++)for(let j=0;j<count;j++){
      const p=indices[sweep%2?count-1-j:j],col=p%w;
      let l=col?4*p-4:4*p,r=col===w-1?4*p:4*p+4,t=p<w?4*p:4*(p-w),b=p>=w*(h-1)?4*p:4*(p+w);
      for(let k=0;k<4;k++)d[4*p+k]=.25*(d[l+k]+d[r+k]+d[t+k]+d[b+k])
    }
  }
  function hasDetail(hole,light,w,h,order,count){
    let edge=0,n=0;
    for(let i=0;i<count;i++){
      const p=order[i];if(p<w*2||p>=w*(h-2)||p%w<2||p%w>=w-2)continue;
      for(const v of [1,-1,w,-w]){
        if(hole[p+v]||hole[p+2*v])continue;
        n++;if(Math.abs(light[p+v]-light[p+2*v])>7)edge++
      }
    }
    return n>0&&edge>=Math.max(3,n*.027)
  }

  // Seek a translation that continues high-contrast structure on both
  // sides of the selection. Score only the visible ring, never hidden RGB.
  // Repeated screen tones can have a non-unit period, unlike straight ink.
  function bridge(d,w,h,hole,L,order,count,force){
    const reach=18,ring=extrema(hole,w,h,reach,true),edge=[],n=w*h;
    for(let i=w+1;i<n-w-1;i++){
      if(!ring[i]||hole[i]||hole[i-1]||hole[i+1]||hole[i-w]||hole[i+w]||i%w<1||i%w===w-1)continue;
      const contrast=Math.max(Math.abs(L[i-1]-L[i]),Math.abs(L[i+1]-L[i]),Math.abs(L[i-w]-L[i]),Math.abs(L[i+w]-L[i]));
      if(contrast>14)edge.push(i)
    }
    if(edge.length<14)return 0;
    let chosen,score=Infinity;
    const step=Math.max(1,Math.floor(edge.length/620));
    for(let dy=0;dy<=reach;dy++)for(let dx=dy?-reach:1;dx<=reach;dx++){
      const length=Math.hypot(dx,dy);
      if(length>reach||Math.abs(dx)>=w||dy>=h)continue;
      let sum=0,m=0;
      const shift=dy*w+dx;
      for(let j=0;j<edge.length;j+=step){
        const p=edge[j],x=p%w;
        for(let s=-1;s<=1;s+=2){
          const q=p+s*shift;
          if(q<0||q>=n||hole[q]||x+s*dx<0||x+s*dx>=w)continue;
          sum+=Math.min(85,Math.abs(L[p]-L[q]));m++
        }
      }
      if(m<edge.length/step*.85)continue;
      const loss=sum/m+length*.16;
      if(loss<score){chosen=[shift,dx];score=loss}
    }
    if(!chosen||score>(force?24:4.3))return 0;
    const [shift,dx]=chosen,limit=force?46:15;
    let done=0;
    // Each lattice ray is processed once. If the far side disagrees,
    // retain the independent harmonic or texture estimate for that ray.
    for(let i=0;i<count;i++){
      const p=order[i],x=p%w;
      const start=p-shift;
      if(start<0||x-dx<0||x-dx>=w||hole[start])continue;
      let end=p+shift,z=x+dx;
      while(end<n&&z>=0&&z<w&&hole[end]){end+=shift;z+=dx}
      if(end>=n||z<0||z>=w)continue;
      let diff=0;
      for(let c=0;c<3;c++)diff=Math.max(diff,Math.abs(d[4*start+c]-d[4*end+c]));
      if(diff>limit)continue;
      for(let j=p;j<end;j+=shift){
        const a=(j-start)/(end-start);
        for(let k=0;k<4;k++)d[4*j+k]=d[4*start+k]*(1-a)+d[4*end+k]*a;
        done++
      }
    }
    return done
  }

  function repair(ctx,mask,rect,mode,threshold,spread,method='auto',seal=5){
    let {x,y,w,h}=rect;
    if(w<=0||h<=0)return 0;
    const im=ctx.getImageData(x,y,w,h),d=im.data,m=mask.getImageData(x,y,w,h).data;
    const n=w*h,body=new Uint8Array(n),marked=new Uint8Array(n);
    let light=new Float32Array(n);
    for(let i=0;i<n;i++){
      const k=i*4;body[i]=m[k+3]>60?1:0;
      light[i]=.299*d[k]+.587*d[k+1]+.114*d[k+2]
    }
    if(mode==='all')marked.set(body);
    else if(mode==='outline'||mode==='outlineBlack')marked.set(outlineMask(body,light,w,h,threshold,mode==='outlineBlack',seal));
    else{
      const s=Math.max(4,Math.min(32,Math.round(ctx.canvas.width/100)));
      const dark=mode==='dark';
      let closed=extrema(extrema(light,w,h,s,dark),w,h,s,!dark);
      for(let i=0;i<n;i++)if(body[i]&&(dark?closed[i]-light[i]:light[i]-closed[i])>threshold)marked[i]=1
    }
    const todo=spread?extrema(marked,w,h,spread,true):marked;
    let count=0;
    const q=new Int32Array(n),dist=new Uint16Array(n);
    const offsets=[-w-1,-w,-w+1,-1,1,w-1,w,w+1];
    function around(p,cb){
      let X=p%w;
      for(let t=0;t<8;t++){
        let i=p+offsets[t];
        if(i>=0&&i<n&&Math.abs(i%w-X)<=1)cb(i,t)
      }
    }
    let head=0,tail=0;
    for(let i=0;i<n;i++)if(todo[i]){dist[i]=65535;count++}
    if(count===0||count===n)return 0;
    for(let i=0;i<n;i++)if(todo[i]){
      let edge=false;
      around(i,j=>{if(!todo[j])edge=true});
      if(edge){dist[i]=1;q[tail++]=i}
    }
    // Order the replacement from the mask edge toward its centre.
    while(head<tail){
      const p=q[head++],z=dist[p];
      around(p,i=>{if(dist[i]===65535){dist[i]=z+1;q[tail++]=i}})
    }
    const buf=new Float32Array(d);
    harmonic(buf,todo,w,h,q,tail);
    for(let t=0;t<tail;t++)for(let i=q[t]*4;i<q[t]*4+4;i++)d[i]=buf[i];
    const detail=method==='auto'&&hasDetail(todo,light,w,h,q,tail);
    if(method==='texture'||detail)textureFill(d,w,h,todo,light,q,tail,buf,method);
    if(method==='line'||method==='auto')bridge(d,w,h,todo,light,q,tail,method==='line');
    ctx.putImageData(im,x,y);
    return count
  }
  return {bubble,repair,expand:extrema}
}
const Cleaner=makeCleaner();
if(typeof module!=='undefined')module.exports=Cleaner;
