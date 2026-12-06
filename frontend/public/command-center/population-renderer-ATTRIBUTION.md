# Population globe visual reference

`population-earth-day.webp`, `population-earth-night.webp`, and
`population-earth-normal.webp` were retrieved on 2026-11-29 from the population
demo in [three-screen-lab](https://github.com/agentthink/three-screen-lab), also
distributed at <https://yinweinidongle.github.io/screen-picture-demo/population.html>.

The orthographic composition, atmosphere, scan shell and terrain shader in
`src/components/command-center/globeScene.js` adapt that project's MIT-licensed
renderer. Copyright (c) 2026 yinweinidongle and VIZ / LAB contributors.
The license is retained in `LICENSE-three-screen-lab.txt`.

`population-header.webp` is the same project's header artwork; it is retained
locally to reproduce the requested composition. Dashboard titles and all MES
values are actual HTML/data, rather than baked into this artwork.

The Earth textures are based on Natural Earth public-domain geographic data.
The city-light texture illustrates geography; illuminated locations are not MES
business nodes. Every selectable node and business arc comes from the current
MES response. China province geometry remains the existing DataV `china.json`.
