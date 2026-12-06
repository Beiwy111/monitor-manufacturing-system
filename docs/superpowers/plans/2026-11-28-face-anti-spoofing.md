# Face login anti-spoofing integration

User authorized researching and integrating open-source liveness to reject photo login. Scope: face login, keeping CompreFace identity matching and existing camera guide/password login.

## Design

- CompreFace's documented services/plugins do not supply a built-in anti-spoof classifier. Landmarks/head pose are not proof of liveness.
- Add a loopback-only CPU service using pinned official Silent-Face-Anti-Spoofing MiniFASNet weights and preprocessing (Apache-2.0). Preserve provenance, checksums and license.
- Java independently detects/validates the submitted image, checks passive RGB anti-spoof scores for that same image, then verifies identity. Never trust client boxes or a client assertion of liveness.
- Face login fails closed on unavailable service, invalid output or rejected anti-spoof check; password login remains available. Retain one-time challenge, rate limits, consent, audit and binding freshness checks.
- Return truthful capability/readiness data. Show combined anti-spoof/identity verification while the single backend request is pending, without fabricated stage progression.
- No image or feature persistence in the new service. Keep actual green face tracking and existing simple placeholder.

## Work and verification

1. Vendor/pin minimal model implementation and weights; test decoding, authentication, request bounds, inference and readiness.
2. Add mandatory backend gate and fail-closed integration tests; run face adapter regression suite.
3. Update login copy/privacy and browser interaction tests for rejected anti-spoof checks and unavailable service.
4. Start sidecar locally, restart only the existing MES backend preserving its environment, verify real readiness and read-only UI, capture screenshots.
5. Review integration and document tested limits. Synthetic HTTP tests establish control flow, not attack detection accuracy. Physical print/screen/video acceptance needs representative camera trials; no claim of ISO certification or universal attack rejection.

## Sources

- https://github.com/exadel-inc/CompreFace/blob/master/docs/Face-services-and-plugins.md
- https://github.com/exadel-inc/CompreFace/issues/802
- https://github.com/minivision-ai/Silent-Face-Anti-Spoofing
- https://github.com/minivision-ai/Silent-Face-Anti-Spoofing/blob/master/LICENSE
