<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import Message from 'primevue/message'
import { fetchHealth, type HealthStatus } from '@/api/health'
import { useAuthStore } from '@/stores/auth'

const { t } = useI18n()
const auth = useAuthStore()
const route = useRoute()
const health = ref<HealthStatus | 'CHECKING'>('CHECKING')
const denied = computed(() => route.query.denied === '1')
const passwordChanged = computed(() => route.query.passwordChanged === '1')

onMounted(async () => {
  health.value = await fetchHealth()
})
</script>

<template>
  <section class="flex flex-col gap-4">
    <Message v-if="denied" severity="warn" data-test="denied">{{
      t('errors.ACCESS_DENIED')
    }}</Message>
    <Message v-if="passwordChanged" severity="success" data-test="password-changed">
      {{ t('password.saved') }}
    </Message>

    <h1 class="text-2xl font-semibold m-0">
      {{ t('home.welcome', { name: auth.me?.displayName ?? '' }) }}
    </h1>
    <p class="text-muted-color m-0">{{ t('home.comingSoon') }}</p>
    <p class="text-sm text-muted-color m-0" data-test="health">
      {{ t('health.label', { status: t(`health.${health}`) }) }}
    </p>
  </section>
</template>
