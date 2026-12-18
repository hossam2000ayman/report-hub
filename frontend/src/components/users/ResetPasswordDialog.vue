<script setup lang="ts">
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import Button from 'primevue/button'
import Dialog from 'primevue/dialog'
import InputText from 'primevue/inputtext'
import Message from 'primevue/message'
import { usersApi, type User } from '@/api/users'
import { useErrorMessage } from '@/composables/useErrorMessage'
import { generateTemporaryPassword } from '@/utils/temporaryPassword'

const props = defineProps<{ user: User | null }>()
const visible = defineModel<boolean>('visible', { required: true })
const emit = defineEmits<{ reset: [user: User] }>()

const { t } = useI18n()
const { messageFor } = useErrorMessage()

const password = ref('')
const done = ref(false)
const working = ref(false)
const error = ref<string | null>(null)

watch(visible, (open) => {
  if (open) {
    password.value = generateTemporaryPassword()
    done.value = false
    error.value = null
  } else {
    password.value = '' // the password is shown once; don't keep it after the dialog closes
  }
})

async function reset(): Promise<void> {
  if (!props.user) {
    return
  }
  working.value = true
  error.value = null
  try {
    await usersApi.resetPassword(props.user.id, password.value)
    done.value = true
    emit('reset', props.user)
  } catch (failure) {
    error.value = messageFor(failure)
  } finally {
    working.value = false
  }
}
</script>

<template>
  <Dialog
    v-model:visible="visible"
    modal
    :header="t('users.resetPassword')"
    class="w-full max-w-md"
  >
    <div class="flex flex-col gap-4">
      <Message v-if="error" severity="error" role="alert" data-test="reset-error">{{
        error
      }}</Message>
      <p class="m-0">
        {{
          done
            ? t('users.resetDone', { name: props.user?.displayName })
            : t('users.resetConfirm', { name: props.user?.displayName })
        }}
      </p>
      <div class="flex flex-col gap-2">
        <label for="reset-password">{{ t('users.temporaryPassword') }}</label>
        <InputText
          id="reset-password"
          :model-value="password"
          readonly
          dir="ltr"
          class="font-mono"
          data-test="reset-password"
        />
        <small class="text-muted-color">{{ t('users.copyNow') }}</small>
      </div>
      <div class="flex justify-end gap-2">
        <template v-if="!done">
          <Button :label="t('common.cancel')" severity="secondary" @click="visible = false" />
          <Button
            :label="t('users.resetPassword')"
            severity="danger"
            :loading="working"
            data-test="confirm-reset"
            @click="reset"
          />
        </template>
        <Button v-else :label="t('common.close')" @click="visible = false" />
      </div>
    </div>
  </Dialog>
</template>
