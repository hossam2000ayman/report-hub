<script setup lang="ts">
import { RouterLink } from 'vue-router'
import { useI18n } from 'vue-i18n'

const { t } = useI18n()
</script>

<template>
  <section class="flex flex-col gap-3">
    <h1 class="text-2xl font-semibold m-0">{{ t('notFound.title') }}</h1>
    <RouterLink to="/" class="text-primary">{{ t('notFound.back') }}</RouterLink>
  </section>
</template>
