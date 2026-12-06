# 智能制造运营中心

## Intent
Add a polished manufacturing command center to the existing production sidebar. Combine the globe and animated China business arcs of agentthink/three-screen-lab with the China glow/particle presentation of XiaofeiCY/anche_screen_demo. Display actual customer distribution, orders, deliveries, production and equipment from this MES database.

## Approach
Use existing Vue 3 + Three.js + ECharts; add `/production/command-center` with two views: a China-facing globe (default) and a monitor assembly factory. A flat China view provides an alternate business view and a WebGL fallback. Preserve `/system/board` because it is already the manager home and has operational controls. Reusing the old scene would constrain the requested aesthetic; importing entire demo apps would bring unrelated simulated business and duplicate dependencies.

## Data contract
Add authenticated GET `/mes/dashboard/command-center`, admin and manager only. It returns refreshTime, business summary, cities, recentOrders, monthlyOrders, production snapshot, and origin. Business query uses real customer order/header/item tables, customer-role users (shipping_address), and delivery_order.receiver_address. Order destination: latest delivery address, then unambiguous customer profile address. Unlocatable or conflicting destinations are explicitly unlocated. Orders count and amount are counted once per order; quantity summed once per item. Customer nodes represent unique customer enterprises; customerCount includes customer accounts without orders. Canceled/rejected orders are excluded from business volume. Return aggregate city data, no street addresses or personal contact details.

Support all prefecture cities using a bundled static administrative center catalog. Display province-only addresses at province centers, visibly marked as province resolution. Never interpret arbitrary free-form remarks or phone numbers as location. Unlocated records are included in summary but excluded from map arcs. Factory origin must be configured via `mes.command-center.origin` with name/longitude/latitude; absent configuration uses the currently selected customer city (initially highest order volume) as the observation node and labels arcs “客户覆盖示意 · 非物流轨迹”; this conveys geographic coverage, not a fictional intercustomer transaction. Use known real data first; do not synthesize orders or mutate live production metrics. If existing DB is adequate no seeds are necessary. Any future generated demo rows must be explicitly isolated.

## Builder check resolutions
- Customer count is unique nonblank trimmed enterprise names from active customer profiles and orders, never account count; registered accounts are reported separately. Duplicate or conflicting customer profile cities leave those orders unlocated unless a delivery destination resolves them.
- KPI and city ranking scope is cumulative eligible records; monthly trend is the current China calendar month and preceding five months. Show scope in UI.
- Existing database has 22 orders, two registered customers in Beijing/Shenzhen, three PREPARED deliveries and 1,493 ordered monitors. It also contains explicitly named training records; show their count and do not claim external verification of their commercial authenticity. No new seed records are needed.

## UI and interaction
Deep navy background, restrained cyan and warm amber highlights, fine dividers, readable operational typography, hero globe/3D model, three-column dashboard. Header includes view switches, date/time, refresh status, fullscreen. Top KPI strip: customers, mapped cities, business orders, ordered monitors, shipped monitors, amount. Side panels: geography rank, production stage load, monthly order trend, recent orders, equipment state. City selection filters actual orders and highlights arcs; clicking a workshop selects its real workshop metrics. Tooltips, empty/error states, manual retry, 30s polling with no overlapping requests; retain last good data on errors and label it stale.

## Factory
Procedurally build a roofless isometric monitor factory using eight real process stages and nineteen parallel workshops from `productionOverview`. Include conveyors, PCB benches, panel handling, ESD workstations, monitor assembly/testing stations and warehouse racks. Aging, final inspection and packaging are explicitly process-layout illustrations unless backed by existing actual records; do not invent operational statuses. Factory model is an illustrative digital layout, not an engineering drawing. Orbit controls, running-workshop product movement only, selections, resize, DPR cap, reduced motion, offscreen pause, dispose all resources.

## Constraints and builder decisions
Work in current dirty checkout to retain the user's existing uncommitted functionality; never restore/stash unrelated work. New files isolate most implementation; modify routing and menu extras narrowly. No dependency installation required. Bundle geography/texture resources locally with source/license attribution. No external map API keys or network-dependent rendering. No schema changes required if existing customer/delivery geography suffices.

## Acceptance
Frontend production build; focused backend aggregation/location/auth tests; complete backend suite with preexisting failures recorded; live DB/API cross-check; browser checks on 1920x1080 and 1366x768, views, city selection, resize, errors and fullscreen. Evidence screenshots in docs. No random or fixed business KPI data.
