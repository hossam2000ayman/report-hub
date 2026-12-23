<script setup lang="ts">
import { computed, defineAsyncComponent, h, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import DatePicker from 'primevue/datepicker'
import Message from 'primevue/message'
import MultiSelect from 'primevue/multiselect'
import Select from 'primevue/select'
import Skeleton from 'primevue/skeleton'
import SeverityTag from '@/components/SeverityTag.vue'
import { dashboardApi, type Dashboard } from '@/api/dashboard'
import { companyApi, sitesAdminApi, type Site } from '@/api/sites'
import { templatesApi, type TemplateSummary } from '@/api/templates'
import {
  LAST_TEMPLATE_KEY,
  parseFilters,
  resolveFilters,
  toQuery,
  type DashboardFilters,
} from '@/composables/dashboardFilters'
import { useErrorMessage } from '@/composables/useErrorMessage'
import { useAuthStore } from '@/stores/auth'
import { addMonths, dateToMonth, monthIn, monthToDate } from '@/utils/months'
import { formatValue } from '@/utils/numbers'

/** Spec F5 §4, screen S-02: KPIs, alerts and missing uploads for one template, period and sites. */

// H4 performance: ECharts is the biggest part of this page; loaded on its own, after the cards and
// panels have rendered, so the numbers show first (largest contentful paint) and the charts follow.
const KpiCharts = defineAsyncComponent({
  loader: () => import('@/components/dashboard/KpiCharts.vue'),
  loadingComponent: { render: () => h('div', { class: 'h-80', 'aria-hidden': 'true' }) },
  delay: 0,
})

const { t, locale } = useI18n()
const { messageFor } = useErrorMessage()
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const templates = ref<TemplateSummary[]>([])
const sites = ref<Site[]>([])
const zone = ref<string>(Intl.DateTimeFormat().resolvedOptions().timeZone)
const ready = ref(false)
const setupError = ref<unknown>(null)

const data = ref<Dashboard | null>(null)
const loading = ref(false)
const loadError = ref<unknown>(null)

const denied = computed(() => route.query.denied === '1')
const passwordChanged = computed(() => route.query.passwordChanged === '1')
const currentMonth = computed(() => monthIn(new Date(), zone.value))

const filters = computed<DashboardFilters | null>(() =>
  ready.value
    ? resolveFilters(parseFilters(route.query), {
        templates: templates.value,
        lastTemplateId: Number(localStorage.getItem(LAST_TEMPLATE_KEY)) || null,
        currentMonth: currentMonth.value,
      })
    : null,
)

const isAdmin = computed(() => auth.hasRole('ADMIN'))
const noSites = computed(() => ready.value && !isAdmin.value && sites.value.length === 0)

const name = (en: string, ar: string) => (locale.value === 'ar' ? ar : en)
const siteById = computed(() => new Map(sites.value.map((s) => [s.id, s])))
function siteLabel(id: number): string {
  const site = siteById.value.get(id)
  return site ? `${site.code} · ${name(site.nameEn, site.nameAr)}` : `#${id}`
}
function siteCode(id: number): string {
  return siteById.value.get(id)?.code ?? `#${id}`
}
const kpiById = computed(() => new Map((data.value?.kpis ?? []).map((k) => [k.kpiId, k])))

const templateOptions = computed(() =>
  templates.value.map((tpl) => ({ id: tpl.id, label: name(tpl.nameEn, tpl.nameAr) })),
)
const siteOptions = computed(() =>
  sites.value.map((s) => ({
    id: s.id,
    label: s.active ? siteLabel(s.id) : `${siteLabel(s.id)} (${t('dashboard.inactive')})`,
  })),
)

/** Every change goes into the URL (shareable, back button works); the URL drives the data. */
function change(patch: Partial<DashboardFilters>) {
  if (!filters.value) return
  const next = { ...filters.value, ...patch }
  if (patch.templateId !== undefined && patch.templateId !== filters.value.templateId) {
    next.kpiId = null
    localStorage.setItem(LAST_TEMPLATE_KEY, String(patch.templateId))
  }
  void router.push({ query: toQuery(next) })
}

const fromDate = computed({
  get: () => (filters.value ? monthToDate(filters.value.from) : null),
  set: (d: Date | null) => d && change({ from: dateToMonth(d) }),
})
const toDate = computed({
  get: () => (filters.value ? monthToDate(filters.value.to) : null),
  set: (d: Date | null) => d && change({ to: dateToMonth(d) }),
})
/** The pickers keep the period valid: no future month, from ≤ to, at most 36 months (D-3). */
const maxTo = computed(() => monthToDate(currentMonth.value))
const minFrom = computed(() =>
  filters.value ? monthToDate(addMonths(filters.value.to, -35)) : undefined,
)

onMounted(async () => {
  try {
    const [allTemplates, visibleSites, company] = await Promise.all([
      templatesApi.list(),
      sitesAdminApi.list(),
      companyApi.get().catch(() => null), // the browser's zone is a fine fallback; the server decides
    ])
    templates.value = allTemplates
    sites.value = visibleSites
    if (company) zone.value = company.timezone
    ready.value = true
  } catch (error) {
    setupError.value = error
  }
})

// Put the defaults into the URL once, without a new history entry.
watch(filters, (f) => {
  if (f && JSON.stringify(toQuery(f)) !== JSON.stringify(stripNotices(route.query))) {
    void router.replace({ query: { ...noticeQuery(), ...toQuery(f) } })
  }
})

function noticeQuery() {
  const q: Record<string, string> = {}
  if (denied.value) q.denied = '1'
  if (passwordChanged.value) q.passwordChanged = '1'
  return q
}
function stripNotices(query: typeof route.query) {
  const rest = { ...query }
  delete rest.denied
  delete rest.passwordChanged
  return rest
}

let request = 0
watch(
  () => (filters.value ? JSON.stringify({ ...filters.value, kpiId: null }) : null),
  async (key) => {
    if (!key || !filters.value || noSites.value) return
    const mine = ++request
    loading.value = true
    loadError.value = null
    try {
      const answer = await dashboardApi.get(filters.value)
      if (mine === request) data.value = answer
    } catch (error) {
      if (mine === request) {
        loadError.value = error
        data.value = null
      }
    } finally {
      if (mine === request) loading.value = false
    }
  },
)

const missingSites = computed(() => data.value?.missing?.siteIds.map(siteLabel) ?? [])
</script>

<template>
  <section class="flex flex-col gap-4">
    <Message v-if="denied" severity="warn" data-test="denied">{{
      t('errors.ACCESS_DENIED')
    }}</Message>
    <Message v-if="passwordChanged" severity="success" data-test="password-changed">
      {{ t('password.saved') }}
    </Message>

    <div class="flex flex-wrap items-center gap-3">
      <h1 class="text-2xl font-semibold m-0">{{ t('dashboard.title') }}</h1>
      <RouterLink
        v-if="filters"
        :to="{ name: 'reports', query: toQuery(filters) }"
        class="ms-auto inline-flex items-center gap-2 px-3 py-2 rounded-border bg-primary text-primary-contrast no-underline"
        data-test="export-pdf"
      >
        <i class="pi pi-file-pdf" aria-hidden="true" />{{ t('dashboard.exportPdf') }}
      </RouterLink>
    </div>

    <Message v-if="setupError" severity="error" role="alert" data-test="setup-error">
      {{ messageFor(setupError) }}
    </Message>
    <Message v-else-if="ready && templates.length === 0" severity="info" data-test="no-templates">
      {{ t('dashboard.noTemplates') }}
    </Message>
    <Message v-else-if="noSites" severity="info" data-test="no-sites">
      {{ t('dashboard.noSites') }}
    </Message>

    <div v-if="filters" class="flex flex-wrap items-end gap-3" data-test="filters">
      <label class="flex flex-col gap-1 min-w-56">
        <span class="font-medium">{{ t('dashboard.template') }}</span>
        <Select
          :model-value="filters.templateId"
          :options="templateOptions"
          option-label="label"
          option-value="id"
          data-test="template"
          @update:model-value="(id: number) => change({ templateId: id })"
        />
      </label>
      <label class="flex flex-col gap-1">
        <span class="font-medium">{{ t('dashboard.from') }}</span>
        <DatePicker
          v-model="fromDate"
          view="month"
          date-format="yy-mm"
          :min-date="minFrom"
          :max-date="toDate ?? undefined"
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
          data-test="to"
        />
      </label>
      <label class="flex flex-col gap-1 min-w-64">
        <span class="font-medium">{{ t('dashboard.sites') }}</span>
        <MultiSelect
          :model-value="filters.siteIds"
          :options="siteOptions"
          option-label="label"
          option-value="id"
          :placeholder="t('dashboard.allSites')"
          :max-selected-labels="2"
          filter
          data-test="sites"
          @update:model-value="(ids: number[]) => change({ siteIds: ids })"
        />
      </label>
    </div>

    <Message v-if="loadError" severity="error" role="alert" data-test="load-error">
      {{ messageFor(loadError) }}
    </Message>

    <!-- KPI cards (US-09) -->
    <div
      v-if="loading && !data"
      class="grid gap-3 grid-cols-[repeat(auto-fill,minmax(12rem,1fr))]"
      :aria-label="t('dashboard.loading')"
    >
      <Skeleton v-for="n in 4" :key="n" height="6rem" />
    </div>
    <div
      v-else-if="data"
      class="grid gap-3 grid-cols-[repeat(auto-fill,minmax(12rem,1fr))]"
      :aria-busy="loading"
      data-test="cards"
    >
      <article
        v-for="card in data.kpis"
        :key="card.kpiId"
        class="rounded-border border border-surface bg-surface-0 p-4 flex flex-col gap-2"
        data-test="card"
      >
        <h2 class="text-sm font-medium text-muted-color m-0">
          {{ name(card.nameEn, card.nameAr) }}
        </h2>
        <p v-if="card.value === null" class="text-xl m-0 text-muted-color" data-test="card-value">
          {{ t('dashboard.noData') }}
        </p>
        <p v-else class="text-2xl font-semibold m-0">
          <span dir="ltr" data-test="card-value">{{
            formatValue(card.value, card.unit, locale)
          }}</span>
        </p>
        <SeverityTag :severity="card.severity" class="self-start" />
      </article>
    </div>

    <KpiCharts
      v-if="data && filters"
      :data="data"
      :from="filters.from"
      :to="filters.to"
      :kpi-id="filters.kpiId"
      :site-name="siteLabel"
      :site-code="siteCode"
      @update:kpi-id="(id: number) => change({ kpiId: id })"
    />

    <div v-if="data" class="grid gap-4 lg:grid-cols-2">
      <!-- alerts (US-14) -->
      <section class="rounded-border border border-surface bg-surface-0 p-4" data-test="alerts">
        <h2 class="text-lg font-semibold mt-0">
          {{ t('dashboard.alerts') }} (<span dir="ltr">{{ data.totalAlerts }}</span
          >)
        </h2>
        <p v-if="data.totalAlerts > data.alerts.length" class="text-sm" data-test="alerts-capped">
          {{ t('dashboard.alertsCapped', { shown: data.alerts.length, total: data.totalAlerts }) }}
        </p>
        <p v-if="data.alerts.length === 0" class="text-muted-color m-0" data-test="no-alerts">
          {{ t('dashboard.noAlerts') }}
        </p>
        <ul v-else class="m-0 p-0 list-none flex flex-col gap-2 max-h-96 overflow-auto">
          <li
            v-for="alert in data.alerts"
            :key="`${alert.kpiId}-${alert.siteId}-${alert.month}`"
            class="flex flex-wrap items-center gap-2"
            data-test="alert"
          >
            <SeverityTag :severity="alert.severity" />
            <bdi>{{ siteLabel(alert.siteId) }}</bdi>
            <span>·</span>
            <bdi>{{
              kpiById.get(alert.kpiId)
                ? name(kpiById.get(alert.kpiId)!.nameEn, kpiById.get(alert.kpiId)!.nameAr)
                : alert.kpiCode
            }}</bdi>
            <span dir="ltr" class="text-muted-color">{{ alert.month }}</span>
            <span dir="ltr" class="font-medium ms-auto">{{
              formatValue(alert.value, kpiById.get(alert.kpiId)?.unit, locale)
            }}</span>
          </li>
        </ul>
      </section>

      <!-- missing uploads (US-11, BR-13) -->
      <section class="rounded-border border border-surface bg-surface-0 p-4" data-test="missing">
        <template v-if="data.missing">
          <h2 class="text-lg font-semibold mt-0">
            <i18n-t keypath="dashboard.missing" tag="span" scope="global">
              <template #month
                ><span dir="ltr">{{ data.missing.month }}</span></template
              >
            </i18n-t>
          </h2>
          <p v-if="missingSites.length === 0" class="m-0" data-test="all-uploaded">
            <i class="pi pi-check-circle me-2 text-green-600" aria-hidden="true" />{{
              t('dashboard.allUploaded')
            }}
          </p>
          <ul v-else class="m-0 ps-5" data-test="missing-sites">
            <li v-for="label in missingSites" :key="label">
              <bdi>{{ label }}</bdi>
            </li>
          </ul>
        </template>
        <p v-else class="m-0 text-muted-color" data-test="no-complete-month">
          {{ t('dashboard.noCompleteMonth') }}
        </p>
      </section>
    </div>
  </section>
</template>
