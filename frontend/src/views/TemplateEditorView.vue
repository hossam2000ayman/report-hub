<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import Button from 'primevue/button'
import Checkbox from 'primevue/checkbox'
import InputNumber from 'primevue/inputnumber'
import InputText from 'primevue/inputtext'
import Message from 'primevue/message'
import MultiSelect from 'primevue/multiselect'
import Select from 'primevue/select'
import Skeleton from 'primevue/skeleton'
import { templatesApi, type Template } from '@/api/templates'
import { sitesAdminApi, type Site } from '@/api/sites'
import { useErrorMessage } from '@/composables/useErrorMessage'
import {
  aggregationsFor,
  copyAsNew,
  emptyForm,
  formFromTemplate,
  keyFromHeader,
  newColumn,
  newKpi,
  OPERATOR_SYMBOL,
  OPERATORS,
  toInput,
  type ColumnRow,
  type KpiRow,
  type TemplateForm,
} from '@/composables/templateForm'

const { t, locale } = useI18n()
const route = useRoute()
const router = useRouter()
const { messageFor, fieldMessage } = useErrorMessage()

const templateId = computed(() => (route.params.id ? Number(route.params.id) : null))
const form = ref<TemplateForm>(emptyForm())
const locked = ref(false)
const sites = ref<Site[]>([])
const loading = ref(true)
const saving = ref(false)
const failure = ref<unknown>(null)
const saved = ref(false)

const TYPES = ['NUMBER', 'DATE', 'TEXT'] as const
const typeOptions = computed(() =>
  TYPES.map((value) => ({ value, label: t(`columnType.${value}`) })),
)
const operatorOptions = OPERATORS.map((value) => ({ value, label: OPERATOR_SYMBOL[value] }))
const columnOptions = computed(() =>
  form.value.columns
    .filter((c) => c.key)
    .map((c) => ({
      value: c.key,
      label: locale.value === 'ar' ? c.headerAr || c.key : c.headerEn || c.key,
    })),
)
// New assignments only to active sites; sites already assigned stay visible.
const siteOptions = computed(() =>
  sites.value
    .filter((s) => s.active || form.value.siteIds.includes(s.id))
    .map((s) => ({
      value: s.id,
      label: `${s.code} · ${locale.value === 'ar' ? s.nameAr : s.nameEn}`,
    })),
)
// Errors not tied to an input (e.g. DUPLICATE, or LOCKED on the column list) show at the top.
const generalError = computed(() => {
  if (!failure.value) {
    return null
  }
  const listLevel = fieldMessage(failure.value, 'columns') ?? fieldMessage(failure.value, 'kpis')
  return listLevel ?? messageFor(failure.value)
})

const err = (path: string) => fieldMessage(failure.value, path)

function columnFor(kpi: KpiRow): ColumnRow | undefined {
  return form.value.columns.find((c) => c.key === kpi.columnKey)
}

function aggregationOptions(kpi: KpiRow) {
  return aggregationsFor(columnFor(kpi)?.type).map((value) => ({
    value,
    label: t(`aggregation.${value}`),
  }))
}

/** Live sentence (spec F3 §4), e.g. "Percentage of rows where Temperature (°C) > 30". */
function sentence(kpi: KpiRow): string {
  const column = columnFor(kpi)
  const header = column ? (locale.value === 'ar' ? column.headerAr : column.headerEn) : '…'
  if (kpi.aggregation === 'PCT_OUTSIDE') {
    return t('templates.kpiSentence', {
      column: header,
      op: kpi.rowLimitOp ? OPERATOR_SYMBOL[kpi.rowLimitOp] : '?',
      value: kpi.rowLimitValue ?? '?',
    })
  }
  return `${t(`aggregation.${kpi.aggregation}`)} · ${header}`
}

function onHeaderEn(column: ColumnRow): void {
  if (!column.keyTouched && !locked.value) {
    column.key = keyFromHeader(column.headerEn)
  }
}

function onAggregation(kpi: KpiRow): void {
  if (kpi.aggregation === 'PCT_OUTSIDE' && !kpi.unit) {
    kpi.unit = '%'
  }
}

function addColumn(): void {
  form.value.columns.push(newColumn())
}

function removeColumn(index: number): void {
  form.value.columns.splice(index, 1)
}

function moveColumn(index: number, step: -1 | 1): void {
  const target = index + step
  const columns = form.value.columns
  if (target >= 0 && target < columns.length) {
    ;[columns[index], columns[target]] = [columns[target]!, columns[index]!]
  }
}

function addKpi(): void {
  const firstNumber = form.value.columns.find((c) => c.type === 'NUMBER' && c.key)
  form.value.kpis.push(newKpi(firstNumber?.key ?? ''))
}

async function load(): Promise<void> {
  loading.value = true
  try {
    sites.value = await sitesAdminApi.list()
    const copyFrom = Number(route.query.copy)
    if (templateId.value) {
      const template: Template = await templatesApi.get(templateId.value)
      form.value = formFromTemplate(template)
      locked.value = template.locked
    } else if (copyFrom) {
      form.value = copyAsNew(await templatesApi.get(copyFrom), {
        en: t('templates.copySuffixEn'),
        ar: t('templates.copySuffixAr'),
      })
    }
    saved.value = route.query.created === '1' // just created (the page re-opened in edit mode)
  } catch (error) {
    failure.value = error
  } finally {
    loading.value = false
  }
}

async function save(): Promise<void> {
  saving.value = true
  failure.value = null
  saved.value = false
  try {
    if (templateId.value) {
      const updated = await templatesApi.update(templateId.value, toInput(form.value))
      form.value = formFromTemplate(updated)
      locked.value = updated.locked
      saved.value = true
    } else {
      const created = await templatesApi.create(toInput(form.value))
      await router.replace({ path: `/templates/${created.id}/edit`, query: { created: '1' } })
      saved.value = true
    }
  } catch (error) {
    failure.value = error
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
  <section class="flex flex-col gap-6">
    <div class="flex flex-wrap items-center justify-between gap-4">
      <h1 class="text-2xl font-semibold m-0">
        {{ templateId ? t('templates.edit') : t('templates.create') }}
      </h1>
      <Button
        v-if="templateId"
        :label="t('templates.copyAsNew')"
        icon="pi pi-copy"
        severity="secondary"
        data-test="copy"
        @click="router.push({ path: '/templates/new', query: { copy: templateId } })"
      />
    </div>

    <div v-if="loading" class="flex flex-col gap-2" data-test="loading">
      <Skeleton v-for="row in 4" :key="row" height="2.5rem" />
    </div>

    <form v-else class="flex flex-col gap-6" novalidate @submit.prevent="save">
      <Message v-if="locked" severity="info" data-test="locked-banner">
        {{ t('templates.lockedBanner') }}
      </Message>
      <Message v-if="saved" severity="success" closable data-test="saved" @close="saved = false">
        {{ t('templates.saved') }}
      </Message>
      <Message v-if="generalError" severity="error" role="alert" data-test="error">
        {{ generalError }}
      </Message>

      <!-- Names -->
      <div class="grid gap-4 md:grid-cols-2">
        <div class="flex flex-col gap-2">
          <label for="t-name-en">{{ t('sites.nameEn') }}</label>
          <InputText
            id="t-name-en"
            v-model="form.nameEn"
            dir="ltr"
            maxlength="120"
            data-test="name-en"
          />
          <small v-if="err('nameEn')" class="text-red-600">{{ err('nameEn') }}</small>
        </div>
        <div class="flex flex-col gap-2">
          <label for="t-name-ar">{{ t('sites.nameAr') }}</label>
          <InputText
            id="t-name-ar"
            v-model="form.nameAr"
            dir="rtl"
            lang="ar"
            maxlength="120"
            data-test="name-ar"
          />
          <small v-if="err('nameAr')" class="text-red-600">{{ err('nameAr') }}</small>
        </div>
      </div>

      <!-- Columns -->
      <fieldset class="flex flex-col gap-3 border border-surface rounded-border p-4">
        <legend class="px-2 font-semibold">{{ t('templates.columns') }}</legend>
        <div
          v-for="(column, i) in form.columns"
          :key="column.uid"
          class="grid gap-2 md:grid-cols-12 items-start border-b border-surface pb-3"
          data-test="column-row"
        >
          <div class="md:col-span-3 flex flex-col gap-1">
            <InputText
              v-model="column.headerEn"
              :placeholder="t('templates.headerEn')"
              :aria-label="t('templates.headerEn')"
              dir="ltr"
              :invalid="!!err(`columns[${i}].headerEn`)"
              data-test="header-en"
              @input="onHeaderEn(column)"
            />
            <small v-if="err(`columns[${i}].headerEn`)" class="text-red-600">{{
              err(`columns[${i}].headerEn`)
            }}</small>
          </div>
          <div class="md:col-span-3 flex flex-col gap-1">
            <InputText
              v-model="column.headerAr"
              :placeholder="t('templates.headerAr')"
              :aria-label="t('templates.headerAr')"
              dir="rtl"
              lang="ar"
              :invalid="!!err(`columns[${i}].headerAr`)"
              data-test="header-ar"
            />
            <small v-if="err(`columns[${i}].headerAr`)" class="text-red-600">{{
              err(`columns[${i}].headerAr`)
            }}</small>
          </div>
          <div class="md:col-span-2 flex flex-col gap-1">
            <InputText
              v-model="column.key"
              :placeholder="t('templates.key')"
              :aria-label="t('templates.key')"
              dir="ltr"
              class="font-mono"
              :disabled="locked"
              :invalid="!!err(`columns[${i}].key`)"
              data-test="key"
              @input="column.keyTouched = true"
            />
            <small v-if="err(`columns[${i}].key`)" class="text-red-600">{{
              err(`columns[${i}].key`)
            }}</small>
          </div>
          <div class="md:col-span-2 flex flex-col gap-1">
            <Select
              v-model="column.type"
              :options="typeOptions"
              option-label="label"
              option-value="value"
              :aria-label="t('templates.type')"
              :disabled="locked"
              data-test="type"
            />
            <small v-if="err(`columns[${i}].type`)" class="text-red-600">{{
              err(`columns[${i}].type`)
            }}</small>
          </div>
          <div class="md:col-span-2 flex items-center justify-end gap-1">
            <Button
              type="button"
              icon="pi pi-arrow-up"
              text
              size="small"
              :aria-label="t('templates.moveUp')"
              :disabled="i === 0"
              @click="moveColumn(i, -1)"
            />
            <Button
              type="button"
              icon="pi pi-arrow-down"
              text
              size="small"
              :aria-label="t('templates.moveDown')"
              :disabled="i === form.columns.length - 1"
              @click="moveColumn(i, 1)"
            />
            <Button
              type="button"
              icon="pi pi-trash"
              text
              severity="danger"
              size="small"
              :aria-label="t('templates.removeColumn')"
              :disabled="locked"
              data-test="remove-column"
              @click="removeColumn(i)"
            />
          </div>
          <div class="md:col-span-12 flex flex-wrap items-center gap-3 text-sm">
            <label class="flex items-center gap-2">
              <Checkbox v-model="column.required" binary />{{ t('templates.required') }}
            </label>
            <InputText
              v-model="column.unit"
              :placeholder="t('templates.unit')"
              :aria-label="t('templates.unit')"
              class="w-24"
              maxlength="20"
              :disabled="locked"
            />
            <template v-if="column.type === 'NUMBER'">
              <InputNumber
                v-model="column.min"
                :placeholder="t('templates.min')"
                :aria-label="t('templates.min')"
                :use-grouping="false"
                :max-fraction-digits="6"
                input-class="w-24"
                dir="ltr"
              />
              <InputNumber
                v-model="column.max"
                :placeholder="t('templates.max')"
                :aria-label="t('templates.max')"
                :use-grouping="false"
                :max-fraction-digits="6"
                input-class="w-24"
                dir="ltr"
              />
            </template>
            <small v-if="err(`columns[${i}].max`) || err(`columns[${i}].min`)" class="text-red-600">
              {{ err(`columns[${i}].max`) ?? err(`columns[${i}].min`) }}
            </small>
          </div>
        </div>
        <Button
          type="button"
          :label="t('templates.addColumn')"
          icon="pi pi-plus"
          severity="secondary"
          class="self-start"
          :disabled="locked"
          data-test="add-column"
          @click="addColumn"
        />
      </fieldset>

      <!-- KPIs -->
      <fieldset class="flex flex-col gap-3 border border-surface rounded-border p-4">
        <legend class="px-2 font-semibold">{{ t('templates.kpis') }}</legend>
        <p v-if="form.kpis.length === 0" class="m-0 text-muted-color text-sm">
          {{ t('templates.noKpis') }}
        </p>
        <div
          v-for="(kpi, i) in form.kpis"
          :key="kpi.uid"
          class="grid gap-2 md:grid-cols-12 items-start border-b border-surface pb-3"
          data-test="kpi-row"
        >
          <div class="md:col-span-2 flex flex-col gap-1">
            <InputText
              v-model="kpi.code"
              :placeholder="t('templates.code')"
              :aria-label="t('templates.code')"
              dir="ltr"
              class="font-mono"
              :invalid="!!err(`kpis[${i}].code`)"
              data-test="kpi-code"
            />
            <small v-if="err(`kpis[${i}].code`)" class="text-red-600">{{
              err(`kpis[${i}].code`)
            }}</small>
          </div>
          <InputText
            v-model="kpi.nameEn"
            class="md:col-span-3"
            dir="ltr"
            :placeholder="t('sites.nameEn')"
            :aria-label="t('sites.nameEn')"
            data-test="kpi-name-en"
          />
          <InputText
            v-model="kpi.nameAr"
            class="md:col-span-3"
            dir="rtl"
            lang="ar"
            :placeholder="t('sites.nameAr')"
            :aria-label="t('sites.nameAr')"
            data-test="kpi-name-ar"
          />
          <div class="md:col-span-3 flex flex-col gap-1">
            <Select
              v-model="kpi.columnKey"
              :options="columnOptions"
              option-label="label"
              option-value="value"
              :placeholder="t('templates.column')"
              :aria-label="t('templates.column')"
              data-test="kpi-column"
            />
            <small v-if="err(`kpis[${i}].columnKey`)" class="text-red-600">{{
              err(`kpis[${i}].columnKey`)
            }}</small>
          </div>
          <div class="md:col-span-1 flex justify-end">
            <Button
              type="button"
              icon="pi pi-trash"
              text
              severity="danger"
              size="small"
              :aria-label="t('templates.removeKpi')"
              data-test="remove-kpi"
              @click="form.kpis.splice(i, 1)"
            />
          </div>
          <div class="md:col-span-12 flex flex-wrap items-center gap-3 text-sm">
            <Select
              v-model="kpi.aggregation"
              :options="aggregationOptions(kpi)"
              option-label="label"
              option-value="value"
              :aria-label="t('templates.aggregation')"
              data-test="kpi-aggregation"
              @change="onAggregation(kpi)"
            />
            <template v-if="kpi.aggregation === 'PCT_OUTSIDE'">
              <Select
                v-model="kpi.rowLimitOp"
                :options="operatorOptions"
                option-label="label"
                option-value="value"
                :aria-label="t('templates.rowLimit')"
                dir="ltr"
                data-test="kpi-op"
              />
              <InputNumber
                v-model="kpi.rowLimitValue"
                :use-grouping="false"
                :max-fraction-digits="6"
                :aria-label="t('templates.rowLimit')"
                input-class="w-24"
                dir="ltr"
                data-test="kpi-limit"
              />
            </template>
            <InputText
              v-model="kpi.unit"
              :placeholder="t('templates.unit')"
              :aria-label="t('templates.unit')"
              class="w-24"
              maxlength="20"
            />
            <span class="text-muted-color" data-test="kpi-sentence">{{ sentence(kpi) }}</span>
            <small
              v-if="err(`kpis[${i}].rowLimitOp`) || err(`kpis[${i}].aggregation`)"
              class="text-red-600"
            >
              {{ err(`kpis[${i}].rowLimitOp`) ?? err(`kpis[${i}].aggregation`) }}
            </small>
          </div>
        </div>
        <Button
          type="button"
          :label="t('templates.addKpi')"
          icon="pi pi-plus"
          severity="secondary"
          class="self-start"
          data-test="add-kpi"
          @click="addKpi"
        />
      </fieldset>

      <!-- Sites -->
      <div class="flex flex-col gap-2">
        <label for="t-sites">{{ t('templates.sites') }}</label>
        <MultiSelect
          v-model="form.siteIds"
          input-id="t-sites"
          :options="siteOptions"
          option-label="label"
          option-value="value"
          filter
          display="chip"
          data-test="sites"
        />
        <small class="text-muted-color">{{ t('templates.sitesHint') }}</small>
        <small v-if="err('siteIds')" class="text-red-600">{{ err('siteIds') }}</small>
      </div>

      <div class="flex justify-end gap-2">
        <Button
          type="button"
          :label="t('common.cancel')"
          severity="secondary"
          @click="router.push('/templates')"
        />
        <Button type="submit" :label="t('common.save')" :loading="saving" data-test="save" />
      </div>
    </form>
  </section>
</template>
