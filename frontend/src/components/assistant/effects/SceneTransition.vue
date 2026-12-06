<template><Transition name="scene-portal" appear><slot /></Transition></template>
<style>
.scene-portal-enter-active{transition:opacity 240ms ease,transform 300ms cubic-bezier(.2,.75,.2,1),filter 240ms ease}
.scene-portal-enter-from{opacity:0;transform:perspective(1400px) translateY(12px) scale(.965) rotateX(1.5deg);filter:blur(3px)}
.scene-portal-enter-to{opacity:1;transform:none;filter:none}
/* Closing is immediate: authentication/context changes must never retain stale evidence. */
@media(prefers-reduced-motion:reduce){.scene-portal-enter-active{transition:none}.scene-portal-enter-from{transform:none;filter:none}}
</style>
