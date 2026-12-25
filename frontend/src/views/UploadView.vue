<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import Button from 'primevue/button'
import Column from 'primevue/column'
import DataTable from 'primevue/datatable'
import DatePicker from 'primevue/datepicker'
import Message from 'primevue/message'
import ProgressBar from 'primevue/progressbar'
import Select from 'primevue/select'
import Tag from 'primevue/tag'
import { ApiError, type FieldError } from '@/api/client'
import { companyApi, sitesAdminApi, type Site } from '@/api/sites'
import { templatesApi, type Template, type TemplateSummary } from '@/api/templates'
import { uploadsApi, type Upload, type UploadResult } from '@/api/uploads'
import { useErrorMessage } from '@/composables/useErrorMessage'
import SeverityTag from '@/components/SeverityTag.vue'
import { formatValue } from '@/utils/numbers'

/** Spec F4 §4, screen S-03: one file for one site, template and month. */

const MAX_BYTES = 10 * 1024 * 1024 // BR-02; the server checks again
const ALLOWED = ['xlsx', 'csv']

const { t, te, locale } = useI18n()
const { messageFor } = useErrorMessage()

const sites = ref<Site[]>([])
const templates = ref<TemplateSummary[]>([])
const zone = ref<string>(Intl.DateTimeFormat().resolvedOptions().timeZone)
const loadError = ref<unknown>(null)

const siteId = ref<number | null>(null)
const templateId = ref<number | null>(null)
const monthDate = ref<Date | null>(null)
const template = ref<Template | null>(null)

const file = ref<File | null>(null)
const fileError = ref<string | null>(null)
const dragging = ref(false)
const fileInput = ref<HTMLInputElement | null>(null)

const state = ref<'idle' | 'sending' | 'checking'>('idle')
const percent = ref(0)
const result = ref<UploadResult | null>(null)
const failure = ref<unknown>(null)

const active = ref<Upload | null>(null)
const history = ref<Upload[]>([])
const columnFilter = ref<string | null>(null)

/** "2026-10" for a date in the given time zone (BR-07: months are the company's). */
function monthIn(date: Date, timeZone: string): string {
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone,
    year: 'numeric',
    month: '2-digit',
  }).formatToParts(date)
  const year = parts.find((p) => p.type === 'year')?.value
  const mm = parts.find((p) => p.type === 'month')?.value
  return `${year}-${mm}`
}

const currentMonth = computed(() => monthIn(new Date(), zone.value))
/** Future months can't be chosen (spec F4 D-6); the server refuses them too. */
const maxDate = computed(() => {
  const [year, mm] = currentMonth.value.split('-').map(Number)
  return new Date(year!, mm!, 0) // last day of the current month
})
const month = computed(() => {
  const d = monthDate.value
  return d ? `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}` : null
})

const siteOptions = computed(() =>
  sites.value.map((s) => ({
    id: s.id,
    label: `${s.code} · ${locale.value === 'ar' ? s.nameAr : s.nameEn}`,
  })),
)
/** Spec F3 D-4: only templates assigned to the chosen site. */
const templateOptions = computed(() =>
  templates.value
    .filter((tpl) => siteId.value !== null && tpl.siteIds.includes(siteId.value))
    .map((tpl) => ({ id: tpl.id, label: locale.value === 'ar' ? tpl.nameAr : tpl.nameEn })),
)
const ready = computed(
  () =>
    siteId.value !== null &&
    templateId.value !== null &&
    month.value !== null &&
    file.value !== null,
)
const busy = computed(() => state.value !== 'idle')

onMounted(async () => {
  try {
    const [visibleSites, allTemplates, company] = await Promise.all([
      sitesAdminApi.list(),
      templatesApi.list(),
      companyApi.get().catch(() => null), // the browser's zone is a fine fallback; the server decides
    ])
    sites.value = visibleSites.filter((s) => s.active) // BR-08: deactivated sites take no uploads
    templates.value = allTemplates
    if (company) {
      zone.value = company.timezone
    }
    const [year, mm] = currentMonth.value.split('-').map(Number)
    monthDate.value = new Date(year!, mm! - 2, 1) // default: last month
    if (sites.value.length === 1) {
      siteId.value = sites.value[0]!.id
    }
  } catch (error) {
    loadError.value = error
  }
})

watch(siteId, () => {
  if (!templateOptions.value.some((o) => o.id === templateId.value)) {
    templateId.value = templateOptions.value.length === 1 ? templateOptions.value[0]!.id : null
  }
})

watch(templateId, async (id) => {
  template.value = null
  if (id !== null) {
    template.value = await templatesApi.get(id).catch(() => null) // only for min/max wording
  }
})

watch([siteId, templateId, month], () => {
  result.value = null
  failure.value = null
  void loadExisting()
})

/** The month's active upload (replace warning) and its versions (US-08). */
async function loadExisting() {
  active.value = null
  history.value = []
  if (siteId.value === null || templateId.value === null || month.value === null) {
    return
  }
  const asked = [siteId.value, templateId.value, month.value]
  try {
    const page = await uploadsApi.list({
      siteId: siteId.value,
      templateId: templateId.value,
      month: month.value,
      size: 1,
    })
    const found = page.items[0] ?? null
    const versions = found ? await uploadsApi.history(found.id) : []
    if (asked.join() === [siteId.value, templateId.value, month.value].join()) {
      active.value = found
      history.value = versions
    }
  } catch {
    // the warning and history are a help, not a requirement: the upload itself still works
  }
}

function choose(candidate: File | undefined | null) {
  fileError.value = null
  result.value = null
  failure.value = null
  if (!candidate) {
    return
  }
  const extension = candidate.name.includes('.')
    ? candidate.name.split('.').pop()!.toLowerCase()
    : ''
  if (!ALLOWED.includes(extension)) {
    fileError.value = t('upload.wrongType')
    file.value = null
  } else if (candidate.size > MAX_BYTES) {
    fileError.value = t('upload.tooBig')
    file.value = null
  } else {
    file.value = candidate
  }
}

function onPicked(event: Event) {
  const input = event.target as HTMLInputElement
  choose(input.files?.[0])
  input.value = '' // choosing the same file again still fires "change"
}

function onDrop(event: DragEvent) {
  dragging.value = false
  choose(event.dataTransfer?.files?.[0])
}

async function send() {
  if (!ready.value || busy.value) {
    return
  }
  result.value = null
  failure.value = null
  columnFilter.value = null
  percent.value = 0
  state.value = 'sending'
  try {
    result.value = await uploadsApi.send(
      {
        siteId: siteId.value!,
        templateId: templateId.value!,
        month: month.value!,
        file: file.value!,
      },
      (progress) => {
        if (progress.phase === 'sending') {
          percent.value = progress.percent
        } else {
          state.value = 'checking'
        }
      },
    )
    file.value = null
    await loadExisting()
  } catch (error) {
    failure.value = error
  } finally {
    state.value = 'idle'
  }
}

// ---- rejected file (422) ----
const rejection = computed(() => {
  const error = failure.value
  if (!(error instanceof ApiError) || error.code !== 'UPLOAD_VALIDATION_FAILED') {
    return null
  }
  const rows = [...error.fieldErrors].sort((a, b) => (a.row ?? 0) - (b.row ?? 0))
  return {
    errors: rows,
    total: Number(error.body.totalErrors ?? rows.length),
    truncated: error.body.truncated === true,
  }
})
const columns = computed(() =>
  rejection.value
    ? [...new Set(rejection.value.errors.map((e) => e.column).filter((c): c is string => !!c))]
    : [],
)
const shownErrors = computed(() =>
  (rejection.value?.errors ?? []).filter(
    (e) => !columnFilter.value || e.column === columnFilter.value,
  ),
)

/** The template column a file header names (either language, any case or spacing; BR-03). */
function columnFor(header: string | undefined) {
  const wanted = header?.trim().toLowerCase().replace(/\s+/g, ' ')
  return template.value?.columns.find(
    (c) =>
      c.headerEn.trim().toLowerCase().replace(/\s+/g, ' ') === wanted ||
      c.headerAr.trim().toLowerCase().replace(/\s+/g, ' ') === wanted,
  )
}

/** The problem in the user's language; min/max come from the template (spec F4 §4). */
function problemText(error: FieldError): string {
  const key = `rowErrors.${error.code}`
  if (!te(key)) {
    return error.message
  }
  const column = columnFor(error.column)
  if (error.code === 'BELOW_MIN' || error.code === 'ABOVE_MAX') {
    const limit = error.code === 'BELOW_MIN' ? column?.min : column?.max
    return limit === undefined || limit === null
      ? error.message
      : t(key, { min: limit, max: limit })
  }
  return t(key, { month: month.value ?? '' })
}

// ---- other failures (403, 409, 413, 415, 503, network) ----
const banner = computed(() => {
  const error = failure.value
  if (!error || rejection.value) {
    return null
  }
  if (error instanceof ApiError && typeof error.body.reason === 'string') {
    const key = `uploadReasons.${error.body.reason}`
    if (te(key)) {
      return t(key)
    }
  }
  return messageFor(error)
})

function formatTime(iso: string) {
  return new Intl.DateTimeFormat(locale.value === 'ar' ? 'ar-EG' : 'en-GB', {
    dateStyle: 'medium',
    timeStyle: 'short',
    numberingSystem: 'latn', // F5 D-7: Latin digits everywhere
  }).format(new Date(iso))
}

function formatSize(bytes: number) {
  return bytes < 1024 * 1024
    ? `${Math.max(1, Math.round(bytes / 1024))} KB`
    : `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

/** US-14: the upload's alerts name their KPI in the user's language, with its unit. */
function kpiOf(code: string) {
  return template.value?.kpis.find((k) => k.code === code)
}
function kpiLabel(code: string) {
  const kpi = kpiOf(code)
  return kpi ? (locale.value === 'ar' ? kpi.nameAr : kpi.nameEn) : code
}
function kpiUnit(code: string) {
  return kpiOf(code)?.unit
}

const excelUrl = computed(() =>
  templateId.value === null
    ? null
    : templatesApi.excelUrl(templateId.value, locale.value === 'ar' ? 'ar' : 'en'),
)
</script>

<template>
  <section class="flex flex-col gap-4 max-w-4xl">
    <h1 class="text-2xl font-semibold m-0">{{ t('upload.title') }}</h1>

    <Message v-if="loadError" severity="error" role="alert" data-test="load-error">
      {{ messageFor(loadError) }}
    </Message>
    <Message v-else-if="sites.length === 0 && monthDate" severity="info" data-test="no-sites">
      {{ t('upload.noSites') }}
    </Message>

    <div class="grid gap-4 sm:grid-cols-3">
      <label class="flex flex-col gap-1">
        <span class="font-medium">{{ t('upload.site') }}</span>
        <Select
          v-model="siteId"
          :options="siteOptions"
          option-label="label"
          option-value="id"
          :placeholder="t('upload.chooseSite')"
          :disabled="busy"
          data-test="site"
        />
      </label>
      <label class="flex flex-col gap-1">
        <span class="font-medium">{{ t('upload.template') }}</span>
        <Select
          v-model="templateId"
          :options="templateOptions"
          option-label="label"
          option-value="id"
          :placeholder="t('upload.chooseTemplate')"
          :disabled="busy || siteId === null"
          data-test="template"
        />
        <small v-if="siteId !== null && templateOptions.length === 0" data-test="no-templates">
          {{ t('upload.noTemplates') }}
        </small>
      </label>
      <label class="flex flex-col gap-1">
        <span class="font-medium">{{ t('upload.month') }}</span>
        <DatePicker
          v-model="monthDate"
          view="month"
          date-format="yy-mm"
          :max-date="maxDate"
          :disabled="busy"
          data-test="month"
        />
      </label>
    </div>

    <Message v-if="active" severity="warn" data-test="replace-warning">
      <i18n-t keypath="upload.replaceWarning" tag="span" scope="global">
        <template #version>{{ active.version }}</template>
        <template #name
          ><bdi>{{ active.uploadedBy }}</bdi></template
        >
        <template #time
          ><bdi>{{ formatTime(active.uploadedAt) }}</bdi></template
        >
      </i18n-t>
    </Message>

    <div
      class="flex flex-col items-center gap-3 rounded-border border-2 border-dashed p-6 text-center"
      :class="dragging ? 'border-primary bg-primary-50' : 'border-surface-300'"
      data-test="dropzone"
      @dragover.prevent="dragging = true"
      @dragleave="dragging = false"
      @drop.prevent="onDrop"
    >
      <i class="pi pi-upload text-3xl text-muted-color" aria-hidden="true" />
      <p class="m-0">{{ t('upload.drop') }}</p>
      <input
        ref="fileInput"
        type="file"
        accept=".xlsx,.csv"
        class="hidden"
        data-test="file-input"
        @change="onPicked"
      />
      <Button
        :label="t('upload.choose')"
        icon="pi pi-folder-open"
        severity="secondary"
        :disabled="busy"
        @click="fileInput?.click()"
      />
      <small class="text-muted-color">{{ t('upload.limits') }}</small>
      <p v-if="file" class="m-0" data-test="chosen">
        <i18n-t keypath="upload.chosen" tag="span" scope="global">
          <template #name
            ><bdi dir="ltr">{{ file.name }}</bdi></template
          >
          <template #size
            ><span dir="ltr">{{ formatSize(file.size) }}</span></template
          >
        </i18n-t>
        <Button
          icon="pi pi-times"
          text
          size="small"
          :aria-label="t('upload.remove')"
          :disabled="busy"
          @click="file = null"
        />
      </p>
      <small v-if="fileError" class="text-red-600" role="alert" data-test="file-error">{{
        fileError
      }}</small>
      <a
        v-if="excelUrl"
        :href="excelUrl"
        download
        class="text-primary text-sm"
        data-test="download-template"
      >
        <i class="pi pi-download me-1" aria-hidden="true" />{{ t('upload.downloadTemplate') }}
      </a>
    </div>

    <div class="flex flex-wrap items-center gap-4">
      <Button
        :label="t('upload.send')"
        icon="pi pi-cloud-upload"
        :disabled="!ready || busy"
        :loading="busy"
        data-test="send"
        @click="send"
      />
      <div v-if="state === 'sending'" class="flex-1 min-w-48" data-test="progress">
        <ProgressBar :value="percent" :show-value="false" />
        <small>{{ t('upload.sending', { percent }) }}</small>
      </div>
      <span v-else-if="state === 'checking'" data-test="checking">
        <i class="pi pi-spin pi-spinner me-2" aria-hidden="true" />{{ t('upload.checking') }}
      </span>
    </div>

    <Message v-if="result" severity="success" role="status" data-test="accepted">
      {{ t('upload.accepted', { rows: result.upload.rowCount, version: result.upload.version }) }}
      <template v-if="result.replacedPrevious">
        {{ t('upload.replaced', { version: result.upload.version - 1 }) }}
      </template>
    </Message>
    <div v-if="result && result.alerts.length > 0" data-test="alerts">
      <h2 class="text-lg font-semibold">
        {{ t('upload.alerts', { count: result.alerts.length }) }}
      </h2>
      <ul class="m-0 p-0 list-none flex flex-col gap-2">
        <li
          v-for="alert in result.alerts"
          :key="alert.kpiId"
          class="flex items-center gap-2"
          data-test="alert"
        >
          <SeverityTag :severity="alert.severity" />
          <bdi>{{ kpiLabel(alert.kpiCode) }}</bdi>
          <span dir="ltr" class="font-medium">{{
            formatValue(alert.value, kpiUnit(alert.kpiCode), locale)
          }}</span>
        </li>
      </ul>
    </div>

    <Message v-if="banner" severity="error" role="alert" data-test="banner">{{ banner }}</Message>

    <div v-if="rejection" class="flex flex-col gap-3" data-test="rejection">
      <Message severity="error" role="alert">{{ t('upload.rejected') }}</Message>
      <p v-if="rejection.truncated" class="m-0" data-test="truncated">
        {{ t('upload.truncated', { shown: rejection.errors.length, total: rejection.total }) }}
      </p>
      <div v-if="columns.length > 1" class="flex items-center gap-2">
        <Select
          v-model="columnFilter"
          :options="columns"
          :placeholder="t('upload.allColumns')"
          show-clear
          data-test="column-filter"
        />
      </div>
      <DataTable
        :value="shownErrors"
        scrollable
        scroll-height="24rem"
        :virtual-scroller-options="shownErrors.length > 100 ? { itemSize: 44 } : undefined"
        data-test="errors"
      >
        <Column :header="t('upload.row')">
          <template #body="{ data }">
            <span dir="ltr" data-test="error-row">{{ data.row ?? '–' }}</span>
          </template>
        </Column>
        <Column :header="t('upload.column')">
          <template #body="{ data }"
            ><bdi>{{ data.column ?? '–' }}</bdi></template
          >
        </Column>
        <Column :header="t('upload.problem')">
          <template #body="{ data }"
            ><span data-test="error-problem">{{ problemText(data) }}</span></template
          >
        </Column>
        <Column :header="t('upload.value')">
          <template #body="{ data }">
            <bdi dir="ltr" class="font-mono" data-test="error-value">{{ data.value ?? '' }}</bdi>
          </template>
        </Column>
      </DataTable>
    </div>

    <div v-if="siteId !== null && templateId !== null && month !== null" data-test="history">
      <h2 class="text-lg font-semibold">{{ t('upload.history') }}</h2>
      <p v-if="history.length === 0" class="text-muted-color m-0" data-test="no-history">
        {{ t('upload.noHistory') }}
      </p>
      <DataTable v-else :value="history" data-key="id" size="small">
        <Column :header="t('upload.version')">
          <template #body="{ data }"
            ><span dir="ltr">{{ data.version }}</span></template
          >
        </Column>
        <Column :header="t('upload.status')">
          <template #body="{ data }">
            <Tag
              :value="t(`upload.status${data.status}`)"
              :severity="data.status === 'ACTIVE' ? 'success' : 'secondary'"
            />
          </template>
        </Column>
        <Column :header="t('upload.rows')">
          <template #body="{ data }"
            ><span dir="ltr">{{ data.rowCount }}</span></template
          >
        </Column>
        <Column :header="t('upload.by')" field="uploadedBy" />
        <Column :header="t('upload.at')">
          <template #body="{ data }"
            ><bdi data-test="history-time">{{ formatTime(data.uploadedAt) }}</bdi></template
          >
        </Column>
      </DataTable>
    </div>
  </section>
</template>
