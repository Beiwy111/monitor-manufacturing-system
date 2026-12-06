# Workbench motion refinement

Goal: adapt the supplied presentation's depth, light, reveal and flowing-line language to the existing white MES workbench.

Design choice: lightweight original SVG/CSS, not the reference's embedded Three.js runtime, assets or fullscreen transitions. Preserve the three columns, typography, API calls, streaming cadence, permission checks and business confirmations.

- [x] Welcome: decorative orbital paths around the existing emblem, one short entrance; stagger heading and shortcuts without holding back interactivity.
- [x] Shortcuts: small perspective lift, directional arrow and icon response on hover/focus. No pointer tracking or render loop.
- [x] Collaboration: highlight only observed RUNNING rows and animate a small light along their timeline; settle when state changes. Keep failed and interrupted records truthful.
- [x] Calculation: reveal actual arriving nodes and highlight the running node, with no synthetic steps, counts or percentages.
- [x] Verify: current component/unit regressions, Vite build, Chrome screenshots at 1440/1920/mobile, running/completed/cancelled events and reduced-motion behavior. Controlled fixtures are explicitly test fixtures, never business evidence.

Acceptance: no layout overflow, no unreadable moving body text, no continuous decorative welcome animation, no new backend calls, no heavyweight dependency. Reduced-motion disables every added animation and transform interaction.

Verification: Vite build passed (existing import/annotation warnings); 83 focused Node tests passed. Chrome checked 1440, 1920 and 390px, reduced motion, hover, RUNNING/completed/cancelled event transitions, IME and keyboard input with zero page errors. A separate live read-only inventory query returned 8 rows; no active collaboration rows remained after completion. Screenshots and reports: backend/assistant/rag/data/motion-refresh/.
