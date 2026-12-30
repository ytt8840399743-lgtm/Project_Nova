import json, struct, urllib.request, os, sys
cfg = json.load(open('theme-avatars.json')); os.makedirs('dist', exist_ok=True)
out, failed = ['# VALIDATION_REPORT', ''], not os.path.exists('CREDITS.md')
if failed: out.append('FAIL: CREDITS.md missing')
for theme, t in cfg['themes'].items():
    own = os.path.exists(t['file']); path = t['file'] if own else 'dist/' + t['file']
    if not own: urllib.request.urlretrieve(t['fallbackUrl'], path)
    out += ['## %s (%s): %s' % (t['avatar'], theme, 'your model' if own else 'PLACEHOLDER, does not match the reference')]
    try:
        b = open(path, 'rb').read(); n = struct.unpack('<I', b[12:16])[0]; ext = json.loads(b[20:20+n])['extensions']
        if 'VRM' in ext:
            v = ext['VRM']; bones = {x['bone'] for x in v['humanoid']['humanBones']}
            faces = {g.get('presetName') for g in v['blendShapeMaster']['blendShapeGroups']}; need = 'a i u e o blink joy angry sorrow fun'
            springs = len(v.get('secondaryAnimation', {}).get('boneGroups', []))
        else:
            v = ext['VRMC_vrm']; bones = set(v['humanoid']['humanBones'])
            faces = set(v.get('expressions', {}).get('preset', {})); need = 'aa ih ou ee oh blink happy angry sad relaxed'
            springs = len(ext.get('VRMC_springBone', {}).get('springs', []))
        miss = [x for x in ['head','neck','spine','hips','leftUpperArm','rightUpperArm','leftUpperLeg','rightUpperLeg'] if x not in bones]
        fingers = [f for f in ['Thumb','Index','Middle','Ring','Little'] if not any(f in x for x in bones)]
        noface = [x for x in need.split() if x not in faces]; mb = len(b) / 1e6
        out += ['- size: %.1f MB%s' % (mb, ' (WARN: over 15 MB)' if mb > 15 else ''), '- missing bones: %s' % (miss or 'none'),
                '- missing finger chains: %s' % (fingers or 'none'), '- missing expressions: %s' % (noface or 'none'), '- spring groups: %d' % springs]
        failed |= bool(miss or noface)
    except Exception as e:
        out.append('- FAIL: not a readable VRM: %r' % e); failed = True
    if own: open('dist/' + t['file'], 'wb').write(open(path, 'rb').read())
out += ['', 'Result: ' + ('FAIL' if failed else 'PASS'), 'Cape clipping and visual likeness are NOT checked automatically.', '', '## Blocker', 'Exact SERAPHINA / VALERIA / AURELIA meshes (hair, cape, harness) cannot be generated from a 2D image in CI. They must be authored in VRoid Studio or Blender.', '## Swap-in', 'Upload seraphina.vrm, valeria.vrm, aurelia.vrm to the repo root on main. No app code change needed.']
open('VALIDATION_REPORT.md', 'w').write('\n'.join(out) + '\n'); print('\n'.join(out)); sys.exit(failed)
