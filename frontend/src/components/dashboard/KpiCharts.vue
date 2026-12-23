<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import Select from 'primevue/select'
import VChart from 'vue-echarts'
import '@/charts'
import SeverityTag from '@/components/SeverityTag.vue'
import type { Dashboard } from '@/api/dashboard'
import { bySiteOption, trendOption, type ChartLabels } from '@/utils/chartOptions'
import { monthsBetween } from '@/utils/months'
import { formatValue } from '@/utils/numbers'

/** US-10: trend by month and sites compared, one KPI at a time (spec F5 D-5). */
const props = defineProps<{
  data: Dashboard
  from: string
  to: string
  /** null = the template's first KPI. */
  kpiId: number | null
  siteName: (id: number) => string
  siteCode: (id: number) => string
}>()
const emit = defineEmits<{ 'update:kpiId': [id: number] }>()
const { t, locale } = useI18n()

const kpi = computed(
  () => props.data.kpis.find((k) => k.kpiId === props.kpiId) ?? props.data.kpis[0] ?? null,
)
const kpiOptions = computed(() =>
  props.data.kpis.map((k) => ({ id: k.kpiId, label: locale.value === 'ar' ? k.nameAr : k.nameEn })),
)
const labels = computed<ChartLabels>(() => ({
  warning: t('dashboard.thresholdWarning'),
  critical: t('dashboard.thresholdCritical'),
  severity: {
    OK: t('severity.OK'),
    WARNING: t('severity.WARNING'),
    CRITICAL: t('severity.CRITICAL'),
  },
}))
const points = computed(() => props.data.trend.filter((p) => p.kpiId === kpi.value?.kpiId))
const bars = computed(() => props.data.bySite.filter((b) => b.kpiId === kpi.value?.kpiId))

const trend = computed(() =>
  kpi.value
    ? trendOption({
        months: monthsBetween(props.from, props.to),
        points: points.value,
        unit: kpi.value.unit,
        threshold: kpi.value.threshold,
        locale: locale.value,
        labels: labels.value,
      })
    : null,
)
const comparison = computed(() =>
  kpi.value
    ? bySiteOption({
        bars: bars.value,
        siteName: props.siteName,
        siteCode: props.siteCode,
        unit: kpi.value.unit,
        threshold: kpi.value.threshold,
        locale: locale.value,
        labels: labels.value,
      })
    : null,
)
</script>

<template>
  <section v-if="kpi" class="flex flex-col gap-3" data-test="charts">
    <label class="flex items-center gap-2">
      <span class="font-medium">{{ t('dashboard.kpi') }}</span>
      <Select
        :model-value="kpi.kpiId"
        :options="kpiOptions"
        option-label="label"
        option-value="id"
        class="min-w-56"
        data-test="kpi"
        @update:model-value="(id: number) => emit('update:kpiId', id)"
      />
    </label>

    <div class="grid gap-4 lg:grid-cols-2">
      <figure class="m-0 rounded-border border border-surface bg-surface-0 p-4" data-test="trend">
        <figcaption class="font-semibold mb-2">{{ t('dashboard.trend') }}</figcaption>
        <p v-if="points.length === 0" class="text-muted-color h-72 m-0" data-test="trend-empty">
          {{ t('dashboard.noData') }}
        </p>
        <!-- vue-echarts' own unlayered CSS sets height: 100%, which beats utilities on the chart -->
        <div v-else class="h-72" dir="ltr">
          <VChart :option="trend!" autoresize :aria-label="t('dashboard.trend')" />
        </div>
        <details v-if="points.length > 0" class="mt-2 text-sm">
          <summary>{{ t('dashboard.table') }}</summary>
          <table class="w-full" data-test="trend-table">
            <tbody>
              <tr v-for="p in points" :key="p.month">
                <td dir="ltr">{{ p.month }}</td>
                <td dir="ltr">{{ formatValue(p.value, kpi.unit, locale) }}</td>
                <td><SeverityTag :severity="p.severity" show-ok /></td>
              </tr>
            </tbody>
          </table>
        </details>
      </figure>

      <figure class="m-0 rounded-border border border-surface bg-surface-0 p-4" data-test="by-site">
        <figcaption class="font-semibold mb-2">{{ t('dashboard.bySite') }}</figcaption>
        <p v-if="bars.length === 0" class="text-muted-color h-72 m-0" data-test="by-site-empty">
          {{ t('dashboard.noData') }}
        </p>
        <!-- vue-echarts' own unlayered CSS sets height: 100%, which beats utilities on the chart -->
        <div v-else class="h-72" dir="ltr">
          <VChart :option="comparison!" autoresize :aria-label="t('dashboard.bySite')" />
        </div>
        <details v-if="bars.length > 0" class="mt-2 text-sm">
          <summary>{{ t('dashboard.table') }}</summary>
          <table class="w-full" data-test="by-site-table">
            <tbody>
              <tr v-for="b in bars" :key="b.siteId">
                <td>
                  <bdi>{{ siteName(b.siteId) }}</bdi>
                </td>
                <td dir="ltr">{{ formatValue(b.value, kpi.unit, locale) }}</td>
                <td><SeverityTag :severity="b.severity" show-ok /></td>
              </tr>
            </tbody>
          </table>
        </details>
      </figure>
    </div>
  </section>
</template>
