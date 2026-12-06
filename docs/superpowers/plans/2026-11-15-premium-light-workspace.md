# MES Premium Light UI Implementation Plan

Goal: refine the existing Vue workspace into a readable, restrained light product UI; keep all actual business, order, evidence and streaming behavior.
Architecture: one workspace-scoped token sheet plus existing layout/component styles; no framework, backend or database changes. Font resources use existing OFL-licensed local Latin WOFF2, with installed Microsoft YaHei/PingFang SC Chinese fallback.

- [x] Audit global typography and actual font assets; replace scattered theme values with scoped typography/color/geometry/motion tokens.
- [x] Rework sidebar/header/welcome hierarchy and responsive spacing; preserve session controls; provide desktop sidebar collapse alongside existing mobile overlay.
- [x] Refine composer, Markdown/tables, order form and actual Agent inspector; no mock execution, cards or data truncation.
- [x] Run existing component/interaction tests and production build.
- [x] Browser verification: 1440x900 and 1920x1080 welcome/chat/expanded input, plus narrow view; real inventory+streaming and existing read-only order-product flow where possible. Verify computed fonts via CDP, text contrast, overflow and errors. Never submit a business order as a visual test.
- [x] Inspect screenshots, correct visual issues, document file list/font sizes/license/resource bytes and validation evidence.

Design: white center, cool off-white rails, charcoal text, muted plum accent only for focus/selection. 64px aligned headers, 240–256px sidebar, 300–320px inspector, 880–960px content width. 30px welcome title, 18px header, 15px messages/composer, 14px navigation/Agent names, minimum 12px metadata. Welcome uses four small business entry rows with concise purpose text; empty inspector does not fill space with uncalled roles. Existing real event auto-expand/collapse remains intact.

Verification scope: real inventory was exercised end to end; order confirm/version/permission behavior is covered by existing component tests. No real business order was created or submitted. See docs/ui-verification/premium-light/README.md.
