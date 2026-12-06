<template>
  <router-view />
</template>

<script setup>
import { useProductionRealtime } from '@/composables/useProductionRealtime'
useProductionRealtime()
</script>
