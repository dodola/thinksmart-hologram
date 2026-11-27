import {ALL_EXTENSIONS} from '@gltf-transform/extensions';
import {NodeIO} from '@gltf-transform/core';
import {weld,prune,simplifyPrimitive} from '@gltf-transform/functions';
import {MeshoptSimplifier} from 'meshoptimizer';
import sharp from 'sharp';
import path from 'node:path';
const input=path.resolve('outputs/hunyuan-motion/character-motion.glb');
const io=new NodeIO().registerExtensions(ALL_EXTENSIONS);const doc=await io.read(input);
const root=doc.getRoot(), animations=root.listAnimations();
const merged=doc.createAnimation('Greeting and turn');
for(const animation of animations){
 for(const s of animation.listSamplers()){merged.addSampler(s);animation.removeSampler(s);}
 for(const c of animation.listChannels()){merged.addChannel(c);animation.removeChannel(c);}
 animation.dispose();
}
await io.write(input,doc);
await MeshoptSimplifier.ready;await doc.transform(weld());
for(const mesh of root.listMeshes())for(const p of mesh.listPrimitives()){
 const before=p.getIndices().getCount()/3;
 if(before>10000)simplifyPrimitive(p,{simplifier:MeshoptSimplifier,ratio:.13,error:.015});
 else if(before>1500) simplifyPrimitive(p,{simplifier:MeshoptSimplifier,ratio:.75,error:.001});
 console.log(mesh.getName(),p.getMaterial().getName(),before,'->',p.getIndices().getCount()/3);
}
for(const t of root.listTextures()){
 let im=sharp(t.getImage());
 if(Math.max(...t.getSize())>2048)im=im.resize({width:2048,height:2048,fit:'inside'});
 t.setMimeType('image/jpeg').setImage(new Uint8Array(await im.removeAlpha().jpeg({quality:90,chromaSubsampling:'4:4:4'}).toBuffer()));
}
await doc.transform(prune());
await io.write('work/android/project/app/src/main/assets/character.glb',doc);
