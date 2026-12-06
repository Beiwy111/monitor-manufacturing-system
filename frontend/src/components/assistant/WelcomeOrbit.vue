<template>
  <!-- Decorative, not a workflow or an indication that any tool has run. -->
  <div class="welcome-orbit" aria-hidden="true">
    <svg class="orbit-drawing" viewBox="0 0 200 100" fill="none">
      <ellipse class="orbit-track" cx="100" cy="52" rx="87" ry="28" transform="rotate(-12 100 52)" pathLength="1" />
      <ellipse class="orbit-track secondary" cx="100" cy="52" rx="65" ry="39" transform="rotate(18 100 52)" pathLength="1" />
      <g class="orbit-satellites">
        <rect x="16" y="55" width="12" height="12" rx="4" />
        <rect x="163" y="23" width="14" height="14" rx="4" />
        <circle cx="139" cy="84" r="4" />
        <circle cx="61" cy="15" r="3" />
      </g>
    </svg>
    <div class="orbit-core"><slot /></div>
  </div>
</template>

<style scoped>
.welcome-orbit { position: relative; width: 200px; height: 100px; isolation: isolate; }
.welcome-orbit::before { content: ''; position: absolute; inset: 8px 26px; border-radius: 50%; background: radial-gradient(ellipse, #e8eeff 0%, #f6f8ff 48%, transparent 72%); z-index: -1; }
.orbit-drawing { position: absolute; inset: 0; width: 100%; height: 100%; overflow: visible; }
.orbit-track { stroke: #afbee8; stroke-width: .8; stroke-dasharray: 1; animation: orbit-reveal 900ms cubic-bezier(.2,.7,.2,1) both; }
.orbit-track.secondary { stroke: #d9e1f2; animation-duration: 1100ms; }
.orbit-satellites { fill: #f7f9ff; stroke: #8ba3e8; stroke-width: 1; animation: satellites-appear 700ms 160ms both; }
.orbit-core { position: absolute; inset: 17px 68px; display: grid; place-items: center; animation: core-arrive 650ms cubic-bezier(.16,1,.3,1) both; }
.orbit-core :deep(svg) { width: 64px; height: 64px; filter: drop-shadow(0 8px 8px #2952e314); }
@keyframes orbit-reveal { from { stroke-dashoffset: 1; opacity: 0; } to { stroke-dashoffset: 0; opacity: 1; } }
@keyframes satellites-appear { from { opacity: 0; } to { opacity: 1; } }
@keyframes core-arrive { from { opacity: 0; transform: translateY(9px) scale(.93); } to { opacity: 1; transform: none; } }
@media (prefers-reduced-motion: reduce) { .orbit-track, .orbit-satellites, .orbit-core { animation: none; } }
</style>
