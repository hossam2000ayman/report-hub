<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import Button from 'primevue/button'
import DatePicker from 'primevue/datepicker'
import Message from 'primevue/message'
import MultiSelect from 'primevue/multiselect'
import Select from 'primevue/select'
import SelectButton from 'primevue/selectbutton'
import { reportsApi } from '@/api/reports'
import { companyApi, sitesAdminApi, type Site } from '@/api/sites'
import { templatesApi, type TemplateSummary } from '@/api/templates'
import { LAST_TEMPLATE_KEY, parseFilters, resolveFilters } from '@/composables/dashboardFilters'
import { useErrorMessage } from '@/composables/useErrorMessage'
import { addMonths, dateToMonth, monthIn, monthToDate } from '@/utils/months'
import { saveBlob } from '@/utils/download'

/** Spec F6 §4, screen S-07: one PDF for a template, period and sites, in Arabic or English. */
const { t, locale } = useI18n()
const { messageFor } = useErrorMessage()
const route = useRoute()

const templates = ref<TemplateSummary[]>([])
const sites = ref<Site[]>([])
const zone = ref<string>(Intl.DateTimeFormat().resolvedOptions().timeZone)
const setupError = ref<unknown>(null)

const templateId = ref<number | null>(null)
const fromDate = ref<Date | null>(null)
const toDate = ref<Date | null>(null)
const siteIds = ref<number[]>([])
const lang = ref<'en' | 'ar'>(locale.value === 'ar' ? 'ar' : 'en')

const generating = ref(false)
const failure = ref<unknown>(null)
const done = ref(false)

const name = (en: string, ar: string) => (locale.value === 'ar' ? ar : en)
const templateOptions = computed(() =>
  templates.value.map((tpl) => ({ id: tpl.id, label: name(tpl.nameEn, tpl.nameAr) })),
)
const siteOptions = computed(() =>
  sites.value.map((s) => ({ id: s.id, label: `${s.code} · ${name(s.nameEn, s.nameAr)}` })),
)
const languages = computed(() => [
  { value: 'en', label: 'English' },
  { value: 'ar', label: 'العربية' },
])
const currentMonth = computed(() => monthIn(new Date(), zone.value))
const maxTo = computed(() => monthToDate(currentMonth.value))
const minFrom = computed(() =>
  toDate.value ? monthToDate(addMonths(dateToMonth(toDate.value), -35)) : undefined,
)
const ready = computed(
  () => templateId.value !== null && fromDate.value !== null && toDate.value !== null,
)

onMounted(async () => {
  try {
    const [allTemplates, visibleSites, company] = await Promise.all([
      templatesApi.list(),
      sitesAdminApi.list(),
      companyApi.get().catch(() => null),
    ])
    templates.value = allTemplates
    sites.value = visibleSites
    if (company) zone.value = company.timezone
    // the same filters and defaults as the dashboard, so "Export PDF" lands pre-filled
    const filters = resolveFilters(parseFilters(route.query), {
      templates: allTemplates,
      lastTemplateId: Number(localStorage.getItem(LAST_TEMPLATE_KEY)) || null,
      currentMonth: currentMonth.value,
    })
    if (filters) {
      templateId.value = filters.templateId
      fromDate.value = monthToDate(filters.from)
      toDate.value = monthToDate(filters.to)
      siteIds.value = filters.siteIds
    }
  } catch (error) {
    setupError.value = error
  }
})

async function generate() {
  if (!ready.value || generating.value) return
  generating.value = true
  failure.value = null
  done.value = false
  try {
    const { blob, fileName } = await reportsApi.generate({
      templateId: templateId.value!,
      from: dateToMonth(fromDate.value!),
      to: dateToMonth(toDate.value!),
      ...(siteIds.value.length > 0 ? { siteIds: siteIds.value } : {}),
      lang: lang.value,
    })
    saveBlob(blob, fileName)
    done.value = true
  } catch (error) {
    failure.value = error
  } finally {
    generating.value = false
  }
}
</script>

<template>
  <section class="flex flex-col gap-4 max-w-3xl">
    <h1 class="text-2xl font-semibold m-0">{{ t('reports.title') }}</h1>
    <p class="m-0 text-muted-color">{{ t('reports.explain') }}</p>

    <Message v-if="setupError" severity="error" role="alert">{{ messageFor(setupError) }}</Message>

    <div class="grid gap-4 sm:grid-cols-2">
      <label class="flex flex-col gap-1 sm:col-span-2">
        <span class="font-medium">{{ t('dashboard.template') }}</span>
        <Select
          v-model="templateId"
          :options="templateOptions"
          option-label="label"
          option-value="id"
          :disabled="generating"
          data-test="template"
        />
      </label>
      <label class="flex flex-col gap-1">
        <span class="font-medium">{{ t('dashboard.from') }}</span>
        <DatePicker
          v-model="fromDate"
          view="month"
          date-format="yy-mm"
          :min-date="minFrom"
          :max-date="toDate ?? maxTo"
          :disabled="generating"
          data-test="from"
        />
      </label>
      <label class="flex flex-col gap-1">
        <span class="font-medium">{{ t('dashboard.to') }}</span>
        <DatePicker
          v-model="toDate"
          view="month"
          date-format="yy-mm"
          :min-date="fromDate ?? undefined"
          :max-date="maxTo"
          :disabled="generating"
          data-test="to"
        />
      </label>
      <label class="flex flex-col gap-1 sm:col-span-2">
        <span class="font-medium">{{ t('dashboard.sites') }}</span>
        <MultiSelect
          v-model="siteIds"
          :options="siteOptions"
          option-label="label"
          option-value="id"
          :placeholder="t('dashboard.allSites')"
          :max-selected-labels="3"
          filter
          :disabled="generating"
          data-test="sites"
        />
      </label>
      <div class="flex flex-col gap-1">
        <span class="font-medium">{{ t('reports.language') }}</span>
        <SelectButton
          v-model="lang"
          :options="languages"
          option-label="label"
          option-value="value"
          :allow-empty="false"
          :disabled="generating"
          data-test="lang"
        />
      </div>
    </div>

    <div class="flex items-center gap-3">
      <Button
        :label="t('reports.generate')"
        icon="pi pi-file-pdf"
        :disabled="!ready || generating"
        :loading="generating"
        data-test="generate"
        @click="generate"
      />
      <span v-if="generating" role="status" data-test="preparing">{{
        t('reports.preparing')
      }}</span>
    </div>

    <Message v-if="done" severity="success" role="status" data-test="done">{{
      t('reports.done')
    }}</Message>
    <Message v-if="failure" severity="error" role="alert" data-test="error">{{
      messageFor(failure)
    }}</Message>
  </section>
</template>
