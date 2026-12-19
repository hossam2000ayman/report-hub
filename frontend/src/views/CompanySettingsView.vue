<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import Button from 'primevue/button'
import InputText from 'primevue/inputtext'
import Message from 'primevue/message'
import Select from 'primevue/select'
import Skeleton from 'primevue/skeleton'
import { companyApi, type Company } from '@/api/sites'
import { useErrorMessage } from '@/composables/useErrorMessage'

const MAX_LOGO_BYTES = 1024 * 1024 // same limit as the server (spec F2 D-4)
const LOGO_TYPES = ['image/png', 'image/jpeg']

const { t } = useI18n()
const { messageFor, fieldMessage } = useErrorMessage()

const saved = ref<Company | null>(null)
const nameEn = ref('')
const nameAr = ref('')
const timezone = ref('')
const loading = ref(true)
const saving = ref(false)
const failure = ref<unknown>(null)
/** A message key, translated when shown, so it follows a language switch. */
const notice = ref<{ key: string; params?: Record<string, unknown> } | null>(null)
const logoVersion = ref(Date.now())
/** The failure (or a client-side message key), translated when shown. */
const logoError = ref<unknown>(null)
const uploading = ref(false)
const fileInput = ref<HTMLInputElement | null>(null)

// The browser's own list of IANA zones (D-9); the server validates the choice. Every current browser
// has Intl.supportedValuesOf (2022+); the project's TypeScript lib doesn't declare it yet.
const supportedValuesOf = (Intl as { supportedValuesOf?: (key: 'timeZone') => string[] })
  .supportedValuesOf
const zones = computed(() => {
  const all = supportedValuesOf ? supportedValuesOf('timeZone') : []
  return all.includes(timezone.value) || !timezone.value ? all : [timezone.value, ...all]
})
const zoneChanged = computed(() => saved.value !== null && timezone.value !== saved.value.timezone)
const logoErrorText = computed(() =>
  typeof logoError.value === 'string'
    ? t(logoError.value)
    : (fieldMessage(logoError.value, 'file') ?? messageFor(logoError.value)),
)
const generalError = computed(() =>
  failure.value && !['nameEn', 'nameAr', 'timezone'].some((f) => fieldMessage(failure.value, f))
    ? messageFor(failure.value)
    : null,
)

function fill(company: Company): void {
  saved.value = company
  nameEn.value = company.nameEn
  nameAr.value = company.nameAr
  timezone.value = company.timezone
}

async function load(): Promise<void> {
  loading.value = true
  try {
    fill(await companyApi.get())
  } catch (error) {
    failure.value = error
  } finally {
    loading.value = false
  }
}

async function save(): Promise<void> {
  saving.value = true
  failure.value = null
  notice.value = null
  try {
    fill(
      await companyApi.update({
        nameEn: nameEn.value,
        nameAr: nameAr.value,
        timezone: timezone.value,
      }),
    )
    notice.value = { key: 'company.saved' }
  } catch (error) {
    failure.value = error
  } finally {
    saving.value = false
  }
}

async function onLogoChosen(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = '' // allow choosing the same file again after an error
  if (!file) {
    return
  }
  logoError.value = null
  // Fast feedback only; the server checks the real bytes again.
  if (!LOGO_TYPES.includes(file.type)) {
    logoError.value = 'errors.UNSUPPORTED_FILE_TYPE'
    return
  }
  if (file.size > MAX_LOGO_BYTES) {
    logoError.value = 'errors.FILE_TOO_LARGE'
    return
  }
  uploading.value = true
  try {
    await companyApi.uploadLogo(file)
    logoVersion.value = Date.now()
    if (saved.value) {
      saved.value = { ...saved.value, hasLogo: true }
    }
    notice.value = { key: 'company.logoSaved' }
  } catch (error) {
    logoError.value = error
  } finally {
    uploading.value = false
  }
}

onMounted(load)
</script>

<template>
  <section class="flex flex-col gap-6 max-w-2xl">
    <h1 class="text-2xl font-semibold m-0">{{ t('company.title') }}</h1>

    <Message v-if="notice" severity="success" closable data-test="notice" @close="notice = null">
      {{ t(notice.key, notice.params ?? {}) }}
    </Message>

    <div v-if="loading" class="flex flex-col gap-2" data-test="loading">
      <Skeleton v-for="row in 3" :key="row" height="2.5rem" />
    </div>

    <form v-else class="flex flex-col gap-4" novalidate @submit.prevent="save">
      <Message v-if="generalError" severity="error" role="alert" data-test="error">
        {{ generalError }}
      </Message>
      <div class="flex flex-col gap-2">
        <label for="company-name-en">{{ t('sites.nameEn') }}</label>
        <InputText
          id="company-name-en"
          v-model="nameEn"
          dir="ltr"
          maxlength="120"
          data-test="name-en"
        />
        <small v-if="fieldMessage(failure, 'nameEn')" class="text-red-600">
          {{ fieldMessage(failure, 'nameEn') }}
        </small>
      </div>
      <div class="flex flex-col gap-2">
        <label for="company-name-ar">{{ t('sites.nameAr') }}</label>
        <InputText
          id="company-name-ar"
          v-model="nameAr"
          dir="rtl"
          lang="ar"
          maxlength="120"
          data-test="name-ar"
        />
        <small v-if="fieldMessage(failure, 'nameAr')" class="text-red-600">
          {{ fieldMessage(failure, 'nameAr') }}
        </small>
      </div>
      <div class="flex flex-col gap-2">
        <label for="company-zone">{{ t('company.timezone') }}</label>
        <Select
          v-model="timezone"
          input-id="company-zone"
          :options="zones"
          filter
          dir="ltr"
          data-test="timezone"
        />
        <small v-if="fieldMessage(failure, 'timezone')" class="text-red-600">
          {{ fieldMessage(failure, 'timezone') }}
        </small>
        <Message v-if="zoneChanged" severity="warn" data-test="zone-warning">
          {{ t('company.timezoneWarning') }}
        </Message>
      </div>
      <div class="flex justify-end">
        <Button type="submit" :label="t('common.save')" :loading="saving" data-test="save" />
      </div>
    </form>

    <div v-if="!loading" class="flex flex-col gap-3 border-t border-surface pt-6">
      <h2 class="text-lg font-semibold m-0">{{ t('company.logo') }}</h2>
      <img
        v-if="saved?.hasLogo"
        :src="companyApi.logoUrl(logoVersion)"
        :alt="t('company.logo')"
        class="max-h-20 max-w-60 object-contain self-start"
        data-test="logo"
      />
      <p v-else class="text-muted-color m-0" data-test="no-logo">{{ t('company.noLogo') }}</p>
      <Message v-if="logoError" severity="error" role="alert" data-test="logo-error">
        {{ logoErrorText }}
      </Message>
      <input
        ref="fileInput"
        type="file"
        accept="image/png,image/jpeg"
        class="hidden"
        data-test="logo-input"
        @change="onLogoChosen"
      />
      <Button
        :label="t('company.uploadLogo')"
        icon="pi pi-upload"
        severity="secondary"
        class="self-start"
        :loading="uploading"
        @click="fileInput?.click()"
      />
    </div>
  </section>
</template>
