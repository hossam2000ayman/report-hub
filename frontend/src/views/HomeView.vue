<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import LanguageSwitch from '@/components/LanguageSwitch.vue'
import { fetchHealth, type HealthStatus } from '@/api/health'

const { t } = useI18n()
const health = ref<HealthStatus | 'CHECKING'>('CHECKING')

onMounted(async () => {
  health.value = await fetchHealth()
})
</script>

<template>
  <main class="home">
    <header class="home__header">
      <h1>{{ t('app.title') }}</h1>
      <LanguageSwitch />
    </header>
    <p>{{ t('app.tagline') }}</p>
    <p data-test="health">{{ t('health.label', { status: t(`health.${health}`) }) }}</p>
  </main>
</template>

<style scoped>
/* Logical properties only (inline = left/right, flips automatically in RTL). */
.home {
  max-inline-size: 48rem;
  margin-inline: auto;
  padding-block: 2rem;
  padding-inline: 1rem;
}

.home__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 1rem;
}
</style>
