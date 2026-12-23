<script setup lang="ts">
import { computed } from 'vue'
import { RouterView, useRoute } from 'vue-router'
import AppShell from '@/components/AppShell.vue'

const route = useRoute()
// Sign-in and the forced password change have no app menu (spec F1 §4).
const withShell = computed(() => route.matched.length > 0 && route.meta.layout !== 'blank')
</script>

<template>
  <AppShell v-if="withShell">
    <RouterView />
  </AppShell>
  <RouterView v-else />
</template>
