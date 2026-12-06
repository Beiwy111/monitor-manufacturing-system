# Visual references and geography

The dashboard is a new implementation for this MES. Visual references:
- https://github.com/agentthink/three-screen-lab (MIT, copyright 2026 yinweinidongle and VIZ / LAB contributors).
- https://github.com/XiaofeiCY/anche_screen_demo (MIT).

Earth texture files `earth-day.jpg` and `earth-night.png` are from three-screen-lab, based on Natural Earth public-domain data. The latter is an illustrative city-light texture and does not represent business activity.
Source: https://github.com/agentthink/three-screen-lab/tree/main/docs/licensing
Natural Earth terms: https://www.naturalearthdata.com/about/terms-of-use/

`china.json` and the server-side administrative center catalog were retrieved from the public Alibaba DataV administrative boundary resource on 2026-11-29:
https://geo.datav.aliyun.com/areas_v3/bound/100000_full.json
City administrative centers: https://geo.datav.aliyun.com/areas_v3/bound/{provinceCode}_full.json
These are administrative center coordinates, not exact customer/factory premises. Province-only addresses are labeled explicitly.
