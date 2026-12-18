<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import Button from 'primevue/button'
import { setLocale } from '@/i18n'

const { t, locale } = useI18n()

function toggle(): void {
  setLocale(locale.value === 'ar' ? 'en' : 'ar')
}
</script>

<template>
  <!-- The label is in the other language, so it's tagged with that language for screen readers. -->
  <Button
    type="button"
    :label="t('language.switchTo')"
    :lang="locale === 'ar' ? 'en' : 'ar'"
    severity="secondary"
    variant="text"
    size="small"
    data-test="language-switch"
    @click="toggle"
  />
</template>
