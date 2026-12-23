<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import Tag from 'primevue/tag'
import type { Severity } from '@/api/dashboard'

/**
 * BR-06 badge (spec F7 §4): colour, icon and text together, never colour alone (accessibility).
 * OK shows nothing unless `showOk` is set.
 */
const props = defineProps<{ severity: Severity; showOk?: boolean }>()
const { t } = useI18n()

const look = computed(() => {
  switch (props.severity) {
    case 'CRITICAL':
      return { severity: 'danger', icon: 'pi pi-times-circle' }
    case 'WARNING':
      return { severity: 'warn', icon: 'pi pi-exclamation-triangle' }
    default:
      return { severity: 'secondary', icon: 'pi pi-check' }
  }
})
</script>

<template>
  <Tag
    v-if="severity !== 'OK' || showOk"
    :value="t(`severity.${severity}`)"
    :severity="look.severity"
    :icon="look.icon"
    data-test="severity"
  />
</template>
