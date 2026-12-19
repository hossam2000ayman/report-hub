<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import Button from 'primevue/button'
import Dialog from 'primevue/dialog'
import InputText from 'primevue/inputtext'
import Message from 'primevue/message'
import ToggleSwitch from 'primevue/toggleswitch'
import { sitesAdminApi, type Site } from '@/api/sites'
import { useErrorMessage } from '@/composables/useErrorMessage'

const props = defineProps<{ site: Site | null }>()
const visible = defineModel<boolean>('visible', { required: true })
const emit = defineEmits<{ saved: [site: Site] }>()

const { t } = useI18n()
const { messageFor, fieldMessage } = useErrorMessage()

const code = ref('')
const nameEn = ref('')
const nameAr = ref('')
const city = ref('')
const active = ref(true)
const saving = ref(false)
const failure = ref<unknown>(null)

const isCreate = computed(() => props.site === null)
// Spec F2 §4: turning a site off is explained before it is saved (BR-08).
const deactivating = computed(() => !isCreate.value && props.site!.active && !active.value)
const FIELDS = ['code', 'nameEn', 'nameAr', 'city']
const generalError = computed(() =>
  failure.value && !FIELDS.some((field) => fieldMessage(failure.value, field))
    ? messageFor(failure.value)
    : null,
)

watch(visible, (open) => {
  if (open) {
    failure.value = null
    code.value = props.site?.code ?? ''
    nameEn.value = props.site?.nameEn ?? ''
    nameAr.value = props.site?.nameAr ?? ''
    city.value = props.site?.city ?? ''
    active.value = props.site?.active ?? true
  }
})

async function save(): Promise<void> {
  saving.value = true
  failure.value = null
  // The server normalises too (D-1); upper-casing here only shows the user what will be saved.
  const body = {
    code: code.value.trim().toUpperCase(),
    nameEn: nameEn.value,
    nameAr: nameAr.value,
    city: city.value.trim() || undefined,
    active: active.value,
  }
  try {
    const saved = isCreate.value
      ? await sitesAdminApi.create(body)
      : await sitesAdminApi.update(props.site!.id, body)
    emit('saved', saved)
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
    :header="isCreate ? t('sites.create') : t('sites.edit')"
    class="w-full max-w-lg"
  >
    <form class="flex flex-col gap-4" novalidate @submit.prevent="save">
      <Message v-if="generalError" severity="error" role="alert" data-test="dialog-error">
        {{ generalError }}
      </Message>

      <div class="flex flex-col gap-2">
        <label for="site-code">{{ t('sites.code') }}</label>
        <!-- Codes like WH-03 must not flip in Arabic. -->
        <InputText
          id="site-code"
          v-model="code"
          dir="ltr"
          maxlength="20"
          class="uppercase"
          :invalid="!!fieldMessage(failure, 'code')"
          data-test="code"
        />
        <small :class="fieldMessage(failure, 'code') ? 'text-red-600' : 'text-muted-color'">
          {{ fieldMessage(failure, 'code') ?? t('sites.codeHint') }}
        </small>
      </div>
      <div class="flex flex-col gap-2">
        <label for="site-name-en">{{ t('sites.nameEn') }}</label>
        <InputText
          id="site-name-en"
          v-model="nameEn"
          dir="ltr"
          maxlength="120"
          :invalid="!!fieldMessage(failure, 'nameEn')"
          data-test="name-en"
        />
        <small v-if="fieldMessage(failure, 'nameEn')" class="text-red-600">
          {{ fieldMessage(failure, 'nameEn') }}
        </small>
      </div>
      <div class="flex flex-col gap-2">
        <label for="site-name-ar">{{ t('sites.nameAr') }}</label>
        <InputText
          id="site-name-ar"
          v-model="nameAr"
          dir="rtl"
          lang="ar"
          maxlength="120"
          :invalid="!!fieldMessage(failure, 'nameAr')"
          data-test="name-ar"
        />
        <small v-if="fieldMessage(failure, 'nameAr')" class="text-red-600">
          {{ fieldMessage(failure, 'nameAr') }}
        </small>
      </div>
      <div class="flex flex-col gap-2">
        <label for="site-city">{{ t('sites.city') }}</label>
        <InputText id="site-city" v-model="city" maxlength="80" data-test="city" />
      </div>

      <div v-if="!isCreate" class="flex items-center gap-3">
        <ToggleSwitch v-model="active" input-id="site-active" data-test="active" />
        <label for="site-active">{{ t('sites.active') }}</label>
      </div>
      <Message v-if="deactivating" severity="warn" data-test="deactivate-warning">
        {{ t('sites.deactivateConfirm') }}
      </Message>

      <div class="flex justify-end gap-2">
        <Button
          type="button"
          :label="t('common.cancel')"
          severity="secondary"
          @click="visible = false"
        />
        <Button
          type="submit"
          :label="deactivating ? t('sites.deactivateAndSave') : t('common.save')"
          :severity="deactivating ? 'warn' : undefined"
          :loading="saving"
          data-test="save"
        />
      </div>
    </form>
  </Dialog>
</template>
