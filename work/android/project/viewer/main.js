import * as THREE from 'three';
import {GLTFLoader} from 'three/examples/jsm/loaders/GLTFLoader.js';
const el=id=>document.getElementById(id);
const canvas=document.querySelector('canvas');
const scene=new THREE.Scene(); scene.background=new THREE.Color(0x111e29);
const camera=new THREE.PerspectiveCamera(), near=.05,far=30,centerY=1.21875,eyeZ=4.375,windowZ=.59;
const windowDistance=eyeZ-windowZ, halfHeight=windowDistance*16/48.95105,maxOffset=windowDistance*Math.tan(Math.PI/12);
let cameraText=window.Chamber?.status() || '拖动屏幕可预览视差';
let lastFace=0,lastDrag=-10000,latestStamp=0,sampleDelay=null,rawX=0,rawY=0,centerX=0,centerV=0,goalX=0,goalY=0,x=0,y=0,manualX=0,manualY=0;
let fps=0,frameCount=0,statsStart=performance.now(),lastFrame=0,renderer,mixer,action,binks=[],playing=false;
const clamp=(v,min,max)=>Math.min(max,Math.max(min,v));
window.cameraStatus=s=>{cameraText=s;el('status').textContent=s;};
window.headSample=(u,v,time)=>{
 if(!Number.isFinite(u+v+time))return;
 lastFace=performance.now();latestStamp=time;rawX=u;rawY=v;
};
function projection(dx,dy){
 const hh=halfHeight, hw=hh*canvas.clientWidth/Math.max(1,canvas.clientHeight);
 const scale=near/windowDistance;
 camera.position.set(dx,centerY+dy,eyeZ);
 camera.projectionMatrix.makePerspective((-hw-dx)*scale,(hw-dx)*scale,(hh-dy)*scale,(-hh-dy)*scale,near,far);
 camera.projectionMatrixInverse.copy(camera.projectionMatrix).invert();
}
function resize(){renderer.setSize(canvas.clientWidth,canvas.clientHeight,false);projection(x,y);}
function play(){
 if(!action)return;
 action.reset().setLoop(THREE.LoopOnce,1);action.clampWhenFinished=true;action.play();playing=true;
}
function render(now){
 requestAnimationFrame(render);if(document.hidden)return;
 const dt=lastFrame?Math.min(.08,(now-lastFrame)/1000):.016;lastFrame=now;
 const face=lastFace&&now-lastFace<750, useDrag=now-lastDrag<1800;
 goalX=useDrag?manualX:face?clamp((rawX-centerX)*1.65,-1,1):0;
 goalY=useDrag?manualY:face?clamp((rawY-centerV)*1.3,-1,1):0;
 const gain=1-Math.exp(-dt*(face||useDrag?10:3.3));
 x+=(goalX*maxOffset-x)*gain;y+=(goalY*.28-y)*gain;projection(x,y);
 if(latestStamp){sampleDelay=Math.max(0,Math.round(Date.now()-latestStamp));latestStamp=0;}
 if(mixer){
    if(playing)mixer.update(dt);
    else{
      const t=(now/1000)%4.7;const blink=t<.10?t/.10:t<.23?1-(t-.10)/.13:0;
      for(const [mesh,i] of binks)mesh.morphTargetInfluences[i]=blink;
    }
 }
 renderer.render(scene,camera);frameCount++;
 if(now-statsStart>=750){
    fps=Math.round(frameCount*1000/(now-statsStart));frameCount=0;statsStart=now;
    el('status').textContent=face?'正在跟随人脸':cameraText;
    const yaw=Math.atan2(x,windowDistance)*180/Math.PI;
    el('metrics').textContent=fps+' FPS  ·  '+yaw.toFixed(1)+'°'+(face&&sampleDelay!==null?'  ·  检测至渲染 '+sampleDelay+' ms':'');
    window.chamberStats={fps,yaw,pitchOffset:y,face:!!face,cameraText,playing,draws:renderer.info.render.calls,triangles:renderer.info.render.triangles};
 }
}
let down=null;
canvas.addEventListener('pointerdown',e=>{canvas.setPointerCapture(e.pointerId);down=[e.clientX,e.clientY,x/maxOffset,y/.28];});
canvas.addEventListener('pointermove',e=>{if(!down)return;manualX=clamp(down[2]+(e.clientX-down[0])*3/canvas.clientWidth,-1,1);manualY=clamp(down[3]-(e.clientY-down[1])*3/canvas.clientHeight,-1,1);lastDrag=performance.now();});
canvas.addEventListener('pointerup',e=>{if(down&&Math.hypot(e.clientX-down[0],e.clientY-down[1])<8)play();down=null;});
canvas.addEventListener('pointercancel',()=>down=null);
el('toggle').onclick=()=>{el('panel').hidden=!el('panel').hidden;el('toggle').setAttribute('aria-expanded',String(!el('panel').hidden));};
el('camera').onclick=()=>window.Chamber?.enableCamera();el('motion').onclick=play;
el('center').onclick=()=>{centerX=performance.now()-lastFace<750?rawX:0;centerV=performance.now()-lastFace<750?rawY:0;manualX=manualY=0;lastDrag=-10000;};
async function start(){
 renderer=new THREE.WebGLRenderer({canvas,antialias:true,alpha:false,powerPreference:'high-performance'});
 renderer.setPixelRatio(Math.min(window.devicePixelRatio||1,1280/Math.max(canvas.clientWidth,canvas.clientHeight)));
 renderer.outputColorSpace=THREE.SRGBColorSpace;renderer.toneMapping=THREE.ACESFilmicToneMapping;renderer.toneMappingExposure=1.03;
 scene.add(new THREE.HemisphereLight(0xebf2ff,0x8f929e,1.45));
 const light=(col,power,pos)=>{const l=new THREE.DirectionalLight(col,power);l.position.set(...pos);scene.add(l);};
 light(0xfff1e7,2.0,[-2,4,3]);light(0xc8e5ff,.75,[2,2,2]);light(0xbfdcff,.65,[0,3,-2]);
 const loader=new GLTFLoader();
 const [room,person]=await Promise.all([loader.loadAsync('room.glb'),loader.loadAsync('character.glb')]);
 scene.add(room.scene,person.scene);mixer=new THREE.AnimationMixer(person.scene);
 if(person.animations.length){action=mixer.clipAction(person.animations[0]);mixer.addEventListener('finished',()=>{playing=false;action.stop();});}
 person.scene.traverse(o=>{if(o.isSkinnedMesh)o.frustumCulled=false;
    if(o.morphTargetDictionary)for(const [n,i] of Object.entries(o.morphTargetDictionary))if(n.startsWith('Blink'))binks.push([o,i]);});
 el('loading').hidden=true;window.addEventListener('resize',resize);resize();requestAnimationFrame(render);
 console.info('CHAMBER_READY '+person.animations.length+' animation, '+binks.length+' lid controls');
}
window.cameraStatus(cameraText);start().catch(e=>{el('loading').textContent='展舱载入失败 · '+e.message;console.error('CHAMBER_ERROR '+e.stack);});
