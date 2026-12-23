<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import Button from 'primevue/button'
import InputText from 'primevue/inputtext'
import Password from 'primevue/password'
import Message from 'primevue/message'
import LanguageSwitch from '@/components/LanguageSwitch.vue'
import { useAuthStore } from '@/stores/auth'
import { useErrorMessage } from '@/composables/useErrorMessage'
import { safeRedirect } from '@/router/guard'
import { demoInfo, type DemoInfo } from '@/api/demo'

const { t } = useI18n()
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const { messageFor } = useErrorMessage()

const email = ref('')
const password = ref('')
const submitting = ref(false)
const error = ref<string | null>(null)
const sessionEnded = computed(() => route.query.ended === '1' && error.value === null)
const demo = ref<DemoInfo | null>(null)

onMounted(async () => {
  demo.value = await demoInfo()
})

/** H3: one click signs in as a demo account (its password is public by design, NFR-06). */
async function signInAs(account: string): Promise<void> {
  if (!demo.value) return
  email.value = account
  password.value = demo.value.password
  await submit()
}

async function submit(): Promise<void> {
  if (submitting.value) {
    return
  }
  submitting.value = true
  error.value = null
  try {
    const me = await auth.signIn(email.value, password.value)
    password.value = '' // never keep a password around longer than needed
    await router.replace(
      me.mustChangePassword ? { name: 'change-password' } : safeRedirect(route.query.redirect),
    )
  } catch (failure) {
    error.value = messageFor(failure)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <main class="min-h-screen flex items-center justify-center p-4">
    <div class="w-full max-w-sm bg-surface-0 border border-surface rounded-border p-6 shadow-sm">
      <div class="flex items-center justify-between mb-6">
        <h1 class="text-2xl font-semibold m-0">{{ t('app.title') }}</h1>
        <LanguageSwitch />
      </div>

      <section
        v-if="demo"
        class="mb-4 rounded-border border border-primary bg-primary-50 p-3 flex flex-col gap-2"
        data-test="demo-banner"
      >
        <p class="m-0 font-medium">{{ t('demo.title') }}</p>
        <p class="m-0 text-sm">
          {{ t('demo.resets', { time: demo.resetsAt }) }}
        </p>
        <div class="flex flex-wrap gap-2">
          <Button
            v-for="account in demo.accounts"
            :key="account.email"
            :label="t('demo.signInAs', { role: t(`roles.${account.role}`) })"
            size="small"
            :loading="submitting && email === account.email"
            :data-test="`demo-${account.role.toLowerCase()}`"
            @click="signInAs(account.email)"
          />
        </div>
      </section>

      <Message v-if="sessionEnded" severity="info" class="mb-4" data-test="session-ended">
        {{ t('auth.sessionEnded') }}
      </Message>
      <Message v-if="error" severity="error" class="mb-4" role="alert" data-test="error">
        {{ error }}
      </Message>

      <form class="flex flex-col gap-4" novalidate @submit.prevent="submit">
        <div class="flex flex-col gap-2">
          <label for="email">{{ t('auth.email') }}</label>
          <InputText
            id="email"
            v-model="email"
            type="email"
            autocomplete="username"
            dir="ltr"
            required
            data-test="email"
          />
        </div>
        <div class="flex flex-col gap-2">
          <label for="password">{{ t('auth.password') }}</label>
          <Password
            v-model="password"
            input-id="password"
            :feedback="false"
            toggle-mask
            fluid
            autocomplete="current-password"
            required
            data-test="password"
          />
        </div>
        <Button
          type="submit"
          :label="submitting ? t('auth.signingIn') : t('auth.signIn')"
          :loading="submitting"
          :disabled="!email || !password"
          data-test="submit"
        />
      </form>
    </div>
  </main>
</template>
