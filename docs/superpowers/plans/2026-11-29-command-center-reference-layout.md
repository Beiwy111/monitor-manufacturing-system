# MES population-reference layout revision

User correction: faithfully follow https://yinweinidongle.github.io/screen-picture-demo/population.html and replace population with MES data. The central small globe is rejected.

- Native 2160×1200 artboard, uniformly fit to available page/fullscreen bounds.
- Header geometry/art and six square slate panels in two columns at x58/568; rows y130/520/880, heights 360/326/286, matching the reference.
- Orthographic globe R570 centered at native screen (1600,850), extending beyond bottom/right; raised ice-blue China R650, white boundary, golden animated connections driven by existing business records.
- Six MES panels: order overview, customer geography, equipment state, current process/batch progress, six-month demand, selected/recent orders. Preserve existing API, truthful unlocated/training disclosures, factory/map switches, selection, refresh, fallback/fullscreen.
- Implementation split: root owns Vue/CSS/scaling/browser acceptance; globe agent owns globeScene.js/local textures only. Preserve unrelated dirty work and existing factory runtime.

Validation: add regression assertions for six left panels taking 47–50% of artboard, full-height globe host, orthographic projection and actual projected earth diameter ≥80% artboard height. Run existing live-data browser checks at desktop/laptop/fullscreen, Node model tests and frontend build; visually compare screenshots to reference. Backend unchanged, no database writes.

Completed: real browser projection reports native globe diameter1140, sixleftcards, bothsizes/fullscreen; buildpassed,5modeltestspassed,13browsercheckspassed. Fixed sharedfactorycanvasdouble-scaling discovered by independentreview, verified host/canvasvisualsizes equal at bothsizes. Reviewed all screenshots. No backend/database changes.
