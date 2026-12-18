<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import Button from 'primevue/button'
import Password from 'primevue/password'
import Message from 'primevue/message'
import LanguageSwitch from '@/components/LanguageSwitch.vue'
import { useAuthStore } from '@/stores/auth'
import { useErrorMessage } from '@/composables/useErrorMessage'

const MIN_CHARACTERS = 10 // same rule as the server's PasswordPolicy (spec F1 §4)

const { t } = useI18n()
const auth = useAuthStore()
const router = useRouter()
const { messageFor, fieldMessage } = useErrorMessage()

const current = ref('')
const next = ref('')
const repeat = ref('')
const submitting = ref(false)
const failure = ref<unknown>(null)
const tried = ref(false)

// Client checks are only for speed; the server checks again (and counts bytes, not characters).
const tooShort = computed(() => [...next.value].length < MIN_CHARACTERS)
const mismatch = computed(() => repeat.value !== next.value)
const newError = computed(() =>
  tried.value && tooShort.value
    ? t('password.tooShortClient')
    : fieldMessage(failure.value, 'newPassword'),
)
const repeatError = computed(() =>
  tried.value && mismatch.value ? t('password.mismatch') : undefined,
)
const currentError = computed(() => fieldMessage(failure.value, 'currentPassword'))
const generalError = computed(() =>
  failure.value && !currentError.value && !fieldMessage(failure.value, 'newPassword')
    ? messageFor(failure.value)
    : null,
)

async function submit(): Promise<void> {
  tried.value = true
  failure.value = null
  if (tooShort.value || mismatch.value || !current.value || submitting.value) {
    return
  }
  submitting.value = true
  try {
    await auth.changePassword(current.value, next.value)
    current.value = next.value = repeat.value = ''
    await router.replace({ name: 'home', query: { passwordChanged: '1' } })
  } catch (error) {
    failure.value = error
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <main class="min-h-screen flex items-center justify-center p-4">
    <div class="w-full max-w-md bg-surface-0 border border-surface rounded-border p-6 shadow-sm">
      <div class="flex items-center justify-between mb-2">
        <h1 class="text-2xl font-semibold m-0">{{ t('password.title') }}</h1>
        <LanguageSwitch />
      </div>
      <p v-if="auth.mustChangePassword" class="text-muted-color mt-0 mb-4">
        {{ t('password.changeRequired') }}
      </p>

      <Message v-if="generalError" severity="error" class="mb-4" role="alert" data-test="error">
        {{ generalError }}
      </Message>

      <form class="flex flex-col gap-4" novalidate @submit.prevent="submit">
        <div class="flex flex-col gap-2">
          <label for="current">{{ t('password.current') }}</label>
          <Password
            v-model="current"
            input-id="current"
            :feedback="false"
            toggle-mask
            fluid
            autocomplete="current-password"
            :invalid="!!currentError"
          />
          <small v-if="currentError" class="text-red-600" data-test="current-error">
            {{ currentError }}
          </small>
        </div>
        <div class="flex flex-col gap-2">
          <label for="new">{{ t('password.new') }}</label>
          <Password
            v-model="next"
            input-id="new"
            :feedback="false"
            toggle-mask
            fluid
            autocomplete="new-password"
            :invalid="!!newError"
          />
          <small v-if="newError" class="text-red-600" data-test="new-error">{{ newError }}</small>
          <small v-else class="text-muted-color">{{ t('password.rules') }}</small>
        </div>
        <div class="flex flex-col gap-2">
          <label for="repeat">{{ t('password.repeat') }}</label>
          <Password
            v-model="repeat"
            input-id="repeat"
            :feedback="false"
            toggle-mask
            fluid
            autocomplete="new-password"
            :invalid="!!repeatError"
          />
          <small v-if="repeatError" class="text-red-600" data-test="repeat-error">
            {{ repeatError }}
          </small>
        </div>
        <Button
          type="submit"
          :label="t('password.save')"
          :loading="submitting"
          data-test="submit"
        />
      </form>
    </div>
  </main>
</template>
