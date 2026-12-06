<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { setLocale } from '@/i18n'

const { t, locale } = useI18n()

function toggle(): void {
  setLocale(locale.value === 'ar' ? 'en' : 'ar')
}
</script>

<template>
  <button type="button" :lang="locale === 'ar' ? 'en' : 'ar'" @click="toggle">
    {{ t('language.switchTo') }}
  </button>
</template>
