<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import Button from 'primevue/button'
import LanguageSwitch from '@/components/LanguageSwitch.vue'
import { useAuthStore, type Role } from '@/stores/auth'
import { demoInfo, type DemoInfo } from '@/api/demo'

interface MenuItem {
  to: string
  label: string
  icon: string
  roles?: Role[]
}

const { t } = useI18n()
const auth = useAuthStore()
const router = useRouter()
const signingOut = ref(false)
const demo = ref<DemoInfo | null>(null)
onMounted(async () => {
  demo.value = await demoInfo()
})

// One list for the whole menu; items with `roles` show only to those roles (Users: ADMIN, F1.5).
// The server checks every call anyway; hiding links is only for comfort.
const allItems = computed<MenuItem[]>(() => [
  { to: '/', label: t('dashboard.title'), icon: 'pi pi-chart-bar' },
  {
    to: '/upload',
    label: t('shell.upload'),
    icon: 'pi pi-cloud-upload',
    roles: ['UPLOADER', 'ADMIN'],
  },
  { to: '/templates', label: t('templates.title'), icon: 'pi pi-table' },
  { to: '/reports', label: t('reports.title'), icon: 'pi pi-file-pdf' },
  { to: '/thresholds', label: t('thresholds.title'), icon: 'pi pi-sliders-h' },
  { to: '/users', label: t('users.title'), icon: 'pi pi-users', roles: ['ADMIN'] },
  { to: '/sites', label: t('sites.title'), icon: 'pi pi-building', roles: ['ADMIN'] },
  {
    to: '/settings/company',
    label: t('company.title'),
    icon: 'pi pi-cog',
    roles: ['ADMIN'],
  },
])
const items = computed(() =>
  allItems.value.filter((item) => !item.roles || auth.hasRole(...item.roles)),
)

async function signOut(): Promise<void> {
  signingOut.value = true
  try {
    await auth.signOut()
  } finally {
    signingOut.value = false
    await router.push({ name: 'sign-in' })
  }
}
</script>

<template>
  <div class="min-h-screen flex flex-col">
    <p
      v-if="demo"
      class="m-0 px-4 py-1 text-center text-sm bg-primary text-primary-contrast"
      role="note"
      data-test="demo-notice"
    >
      {{ t('demo.notice', { time: demo.resetsAt }) }}
    </p>
    <header class="bg-surface-0 border-b border-surface">
      <div class="mx-auto max-w-7xl px-4 py-3 flex flex-wrap items-center gap-4">
        <RouterLink to="/" class="text-lg font-semibold text-primary no-underline">
          {{ t('app.title') }}
        </RouterLink>

        <nav :aria-label="t('shell.menu')" class="flex items-center gap-1">
          <RouterLink
            v-for="item in items"
            :key="item.to"
            :to="item.to"
            class="px-3 py-2 rounded-border text-color no-underline hover:bg-emphasis"
            active-class="bg-highlight"
            data-test="menu-item"
          >
            <i :class="item.icon" class="me-2" aria-hidden="true" />{{ item.label }}
          </RouterLink>
        </nav>

        <div class="ms-auto flex items-center gap-3">
          <span v-if="auth.me" class="text-sm text-muted-color" data-test="signed-in-as">
            {{ t('shell.signedInAs', { name: auth.me.displayName }) }} ·
            {{ t(`roles.${auth.me.role}`) }}
          </span>
          <LanguageSwitch />
          <Button
            :label="t('auth.signOut')"
            icon="pi pi-sign-out"
            severity="secondary"
            size="small"
            :loading="signingOut"
            data-test="sign-out"
            @click="signOut"
          />
        </div>
      </div>
    </header>

    <main class="flex-1 mx-auto w-full max-w-7xl px-4 py-6">
      <slot />
    </main>
  </div>
</template>
