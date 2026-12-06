# Industrial workbench VFX implementation plan

User-authorized scope: implement the detailed visual brief directly; preserve white theme, typography, copy, three columns, permissions, real events and business actions.

## Reference audit and design

The supplied single-file deck bundles Three.js/WebGL2, scene render targets, custom GLSL transitions and a beat timeline. Its custom post chain extracts bright pixels, downsamples/upsamples blur targets, combines bloom, then applies tone/contrast/grain. `portal-in/out`, `flaps`, `fold`, `wash` and `line` composite scene textures. `warmAll` eagerly compiles scenes, while `__deck.test.seek` supports deterministic scene sampling. We inspected office/loop/swarm/lamp frames and the source. Do not transplant embedded artwork, fonts, audio or the runtime bundle.

Adaptation: original glass geometry/Fresnel lighting, blue orbit particles, a low-resolution flowing white/blue/lilac shader; short portal/wash/line entrances (240–550ms). Keep readable DOM text fully outside WebGL.

Architecture: a lazily imported shared Three renderer renders small scenes into ordinary 2D canvas view surfaces; only one WebGL context for this workspace. The aurora is capped below desktop resolution and 15fps; core/icons cap DPR at 1.5 and 30fps. Core bloom uses an offscreen scene texture and a small threshold/blur composite shader. SVG Agent topology binds observed lifecycle/step/handoff events; waiting agents never animate. Native Web Animations/CSS timelines avoid an extra animation dependency.

## Tasks / acceptance

- [x] Implement shared renderer, shaders, disposal, hidden/offscreen pause, reduced-motion and context-loss fallback.
- [x] Add AICore/AuroraBackground and recognizable document/cube/production/scanning icons inside existing footprints; pointer spotlight/tilt without changing card actions.
- [x] Add animated input border, focus and one-shot send pulse; preserve one mounted composer, IME and existing layout transition.
- [x] Add event-derived Agent network and state tests; connect central core to idle/typing/routing/working/completed/error states, no simulated work.
- [x] Add short dialog/result reveals and animate only existing real chart/count values, exact final values retained.
- [x] Build, regression tests, Chrome screenshots/video, WebGL fallback/reduced motion/visibility/disposal checks and a real read-only conversation.

Review focus: compositor cost; no hidden render loops; cancel settles effects; history does not replay completed transfers; pending approval is not completed; dynamic import may resolve after unmount; multiple view surfaces must not allocate multiple WebGL renderers.

Technical references checked: https://threejs.org/docs/pages/WebGLRenderer and https://threejs.org/examples/webgl_postprocessing_unreal_bloom.html . Existing installed Three version 0.185.1. No borrowed reference assets.

## Completion ledger

All six tasks complete. Final build passed; 97 Node tests passed; Windows Chrome authenticated browser suite passed with zero page errors and eight real inventory rows. Both explicit handoffs and verified Supervisor-plan lifecycle dispatch/receipt edges are now projected. Fresh review corrected preview-versus-write core status and fixture SVG sizing; no important findings remain. Exact numeric text is preserved after changing digit container from inline-flex to inline-block. See `docs/assistant-industrial-vfx.md` and the ignored local `industrial-vfx/verification.json` report.

Ruling: kept changes in the user's existing active checkout, since its extensive uncommitted implementation is the requested system and a HEAD-only worktree would omit it. No unrelated files were reset, no business writes executed, no commit/push performed.
Ruling: native CSS/Web Animations instead of a new GSAP dependency; the requested short portal, reflection and reveal effects do not require another timeline runtime.
Ruling: use deterministic digit reveal instead of counting through invented intermediate business metrics; charts animate existing measured series only.
