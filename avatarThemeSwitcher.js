import * as THREE from 'three';
import {GLTFLoader} from 'three/addons/loaders/GLTFLoader.js';
import {VRMLoaderPlugin, VRMUtils} from '@pixiv/three-vrm';

const NAMES = {a:'aa', i:'ih', u:'ou', e:'ee', o:'oh'};
export class AvatarThemeSwitcher {
  constructor(canvas, config) {
    this.config = config; this.canvas = canvas; this.ticket = 0; this.weights = {}; this.waveUntil = 0; this.mood = 'neutral';
    this.renderer = new THREE.WebGLRenderer({canvas, alpha: true, antialias: true});
    this.renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
    this.scene = new THREE.Scene();
    this.camera = new THREE.PerspectiveCamera(30, 1, .1, 20); this.camera.position.set(0, .85, 3.3);
    const sun = new THREE.DirectionalLight(0xffffff, 2); sun.position.set(1, 1, 2);
    this.scene.add(sun, new THREE.AmbientLight(0xffffff, 1));
    this.loader = new GLTFLoader(); this.loader.register(p => new VRMLoaderPlugin(p));
    this.clock = new THREE.Clock(); this.tick = this.tick.bind(this); requestAnimationFrame(this.tick);
  }
  async setTheme(themeId) {
    const t = this.config.themes[themeId]; if (!t) throw new Error('Unknown theme ' + themeId);
    const mine = ++this.ticket;
    this.canvas.style.transition = 'opacity .3s'; this.canvas.style.opacity = 0;   // crossfade hook
    let gltf;
    try { gltf = await this.loader.loadAsync(t.file); }
    catch { gltf = await this.loader.loadAsync(t.fallbackUrl); }
    const vrm = gltf.userData.vrm;
    if (mine !== this.ticket) return VRMUtils.deepDispose(vrm.scene);   // a newer switch won
    this.dispose();
    VRMUtils.rotateVRM0(vrm); this.vrm = vrm; this.scene.add(vrm.scene);
    this.canvas.style.opacity = 1;
  }
  dispose() { if (this.vrm) { this.scene.remove(this.vrm.scene); VRMUtils.deepDispose(this.vrm.scene); this.vrm = null; } }
  setViseme(v, weight) { this.weights[NAMES[v]] = weight; }
  setMood(m) { this.mood = m; }
  gesture() { this.waveUntil = this.clock.elapsedTime + 2.5; }
  tick() {
    requestAnimationFrame(this.tick);
    const w = this.canvas.clientWidth, h = this.canvas.clientHeight, d = this.clock.getDelta(), t = this.clock.elapsedTime;
    this.renderer.setSize(w, h, false); this.camera.aspect = w / h; this.camera.updateProjectionMatrix();
    const v = this.vrm;
    if (v) {
      const E = v.expressionManager, bone = n => v.humanoid.getNormalizedBoneNode(n);
      const z = v.meta.metaVersion === '0' ? 1.2 : -1.2;
      for (const n of Object.values(NAMES)) E.setValue(n, this.weights[n] || 0);
      for (const n of ['happy','angry','sad','relaxed','surprised']) E.setValue(n, 0);
      const found = (this.config.expressionFallback[this.mood] || []).find(n => E.getExpression(n));
      if (found) E.setValue(found, .9);
      E.setValue('blink', t % 4 < .14 ? 1 : 0);
      bone('leftUpperArm').rotation.z = z;
      const wave = t < this.waveUntil;
      bone('rightUpperArm').rotation.z = wave ? z * .7 : -z;
      bone('rightLowerArm').rotation.z = wave ? Math.sin(t * 9) * .6 + z * .6 : 0;
      bone('chest').rotation.x = Math.sin(t * 1.8) * .025;
      bone('head').rotation.y = Math.sin(t * .6) * .15;
      v.update(d);
    }
    this.renderer.render(this.scene, this.camera);
  }
}
