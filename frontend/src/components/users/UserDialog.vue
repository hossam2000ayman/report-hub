<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import Button from 'primevue/button'
import Dialog from 'primevue/dialog'
import InputText from 'primevue/inputtext'
import Message from 'primevue/message'
import MultiSelect from 'primevue/multiselect'
import Select from 'primevue/select'
import ToggleSwitch from 'primevue/toggleswitch'
import { usersApi, type Site, type User } from '@/api/users'
import type { Role } from '@/stores/auth'
import { useErrorMessage } from '@/composables/useErrorMessage'
import { generateTemporaryPassword } from '@/utils/temporaryPassword'

const props = defineProps<{
  /** null = create a new user; otherwise edit this one. */
  user: User | null
  sites: Site[]
  /** The signed-in admin: their own role and status can't change here (spec F1 D-6). */
  selfId: number
}>()
const visible = defineModel<boolean>('visible', { required: true })
const emit = defineEmits<{ saved: [user: User, temporaryPassword: string | null] }>()

const { t, locale } = useI18n()
const { messageFor, fieldMessage } = useErrorMessage()

const ROLES: Role[] = ['ADMIN', 'UPLOADER', 'VIEWER']
const email = ref('')
const displayName = ref('')
const role = ref<Role>('VIEWER')
const active = ref(true)
const siteIds = ref<number[]>([])
const temporaryPassword = ref('')
const saving = ref(false)
const failure = ref<unknown>(null)

const isCreate = computed(() => props.user === null)
const isSelf = computed(() => props.user?.id === props.selfId)
const roleOptions = computed(() => ROLES.map((value) => ({ value, label: t(`roles.${value}`) })))
// New assignments only to active sites; sites the user already has stay listed (with a tag).
const siteOptions = computed(() =>
  props.sites
    .filter((site) => site.active || siteIds.value.includes(site.id))
    .map((site) => ({
      value: site.id,
      label: `${site.code} · ${locale.value === 'ar' ? site.nameAr : site.nameEn}`,
    })),
)
const generalError = computed(() => {
  if (!failure.value) {
    return null
  }
  const anyField = ['email', 'displayName', 'temporaryPassword', 'siteIds'].some((field) =>
    fieldMessage(failure.value, field),
  )
  return anyField ? null : messageFor(failure.value)
})

watch(visible, (open) => {
  if (!open) {
    return
  }
  failure.value = null
  email.value = props.user?.email ?? ''
  displayName.value = props.user?.displayName ?? ''
  role.value = props.user?.role ?? 'VIEWER'
  active.value = props.user?.active ?? true
  siteIds.value = [...(props.user?.siteIds ?? [])]
  temporaryPassword.value = isCreate.value ? generateTemporaryPassword() : ''
})

async function copyPassword(): Promise<void> {
  await navigator.clipboard?.writeText(temporaryPassword.value)
}

async function save(): Promise<void> {
  saving.value = true
  failure.value = null
  const sites = role.value === 'ADMIN' ? [] : siteIds.value
  try {
    const saved = isCreate.value
      ? await usersApi.create({
          email: email.value,
          displayName: displayName.value,
          role: role.value,
          temporaryPassword: temporaryPassword.value,
          siteIds: sites,
        })
      : await usersApi.update(props.user!.id, {
          displayName: displayName.value,
          role: role.value,
          active: active.value,
          siteIds: sites,
        })
    emit('saved', saved, isCreate.value ? temporaryPassword.value : null)
    temporaryPassword.value = ''
    visible.value = false
  } catch (error) {
    failure.value = error
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <Dialog
    v-model:visible="visible"
    modal
    :header="isCreate ? t('users.create') : t('users.edit')"
    class="w-full max-w-lg"
  >
    <form class="flex flex-col gap-4" novalidate @submit.prevent="save">
      <Message v-if="generalError" severity="error" role="alert" data-test="dialog-error">
        {{ generalError }}
      </Message>

      <div v-if="isCreate" class="flex flex-col gap-2">
        <label for="user-email">{{ t('auth.email') }}</label>
        <InputText
          id="user-email"
          v-model="email"
          type="email"
          dir="ltr"
          autocomplete="off"
          :invalid="!!fieldMessage(failure, 'email')"
          data-test="email"
        />
        <small v-if="fieldMessage(failure, 'email')" class="text-red-600">
          {{ fieldMessage(failure, 'email') }}
        </small>
      </div>
      <p v-else class="m-0 text-muted-color" dir="ltr">{{ props.user?.email }}</p>

      <div class="flex flex-col gap-2">
        <label for="user-name">{{ t('users.displayName') }}</label>
        <InputText id="user-name" v-model="displayName" maxlength="100" data-test="name" />
      </div>

      <div class="flex flex-col gap-2">
        <label for="user-role">{{ t('users.role') }}</label>
        <Select
          v-model="role"
          input-id="user-role"
          :options="roleOptions"
          option-label="label"
          option-value="value"
          :disabled="isSelf"
          data-test="role"
        />
        <small v-if="isSelf" class="text-muted-color" data-test="self-hint">
          {{ t('users.selfHint') }}
        </small>
      </div>

      <div v-if="role !== 'ADMIN'" class="flex flex-col gap-2" data-test="sites-field">
        <label for="user-sites">{{ t('users.sites') }}</label>
        <MultiSelect
          v-model="siteIds"
          input-id="user-sites"
          :options="siteOptions"
          option-label="label"
          option-value="value"
          filter
          display="chip"
          :invalid="!!fieldMessage(failure, 'siteIds')"
        />
        <small v-if="fieldMessage(failure, 'siteIds')" class="text-red-600">
          {{ fieldMessage(failure, 'siteIds') }}
        </small>
        <small v-else-if="siteIds.length === 0" class="text-orange-600" data-test="no-sites">
          {{ t('users.noSitesWarning') }}
        </small>
      </div>
      <p v-else class="m-0 text-sm text-muted-color">{{ t('users.adminSeesAll') }}</p>

      <div v-if="!isCreate" class="flex items-center gap-3">
        <ToggleSwitch v-model="active" input-id="user-active" :disabled="isSelf" />
        <label for="user-active">{{ t('users.active') }}</label>
      </div>

      <div v-if="isCreate" class="flex flex-col gap-2">
        <label for="user-password">{{ t('users.temporaryPassword') }}</label>
        <div class="flex gap-2">
          <InputText
            id="user-password"
            v-model="temporaryPassword"
            dir="ltr"
            class="flex-1 font-mono"
            autocomplete="off"
            :invalid="!!fieldMessage(failure, 'temporaryPassword')"
            data-test="password"
          />
          <Button
            type="button"
            icon="pi pi-refresh"
            severity="secondary"
            :aria-label="t('users.generate')"
            @click="temporaryPassword = generateTemporaryPassword()"
          />
          <Button
            type="button"
            icon="pi pi-copy"
            severity="secondary"
            :aria-label="t('users.copy')"
            @click="copyPassword"
          />
        </div>
        <small
          :class="fieldMessage(failure, 'temporaryPassword') ? 'text-red-600' : 'text-muted-color'"
        >
          {{ fieldMessage(failure, 'temporaryPassword') ?? t('users.copyNow') }}
        </small>
      </div>

      <div class="flex justify-end gap-2">
        <Button
          type="button"
          :label="t('common.cancel')"
          severity="secondary"
          @click="visible = false"
        />
        <Button type="submit" :label="t('common.save')" :loading="saving" data-test="save" />
      </div>
    </form>
  </Dialog>
</template>
