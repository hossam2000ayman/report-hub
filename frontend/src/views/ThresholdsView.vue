<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import Button from 'primevue/button'
import Column from 'primevue/column'
import DataTable from 'primevue/datatable'
import Dialog from 'primevue/dialog'
import Message from 'primevue/message'
import Select from 'primevue/select'
import ThresholdDialog from '@/components/thresholds/ThresholdDialog.vue'
import { thresholdsApi, type KpiThreshold, type ThresholdSaved } from '@/api/thresholds'
import { templatesApi, type TemplateSummary } from '@/api/templates'
import { LAST_TEMPLATE_KEY } from '@/composables/dashboardFilters'
import { useErrorMessage } from '@/composables/useErrorMessage'
import { useAuthStore } from '@/stores/auth'
import { formatValue } from '@/utils/numbers'

/** Spec F7 §4, screen S-08: everyone sees the limits; only admins change them (the server too). */
const { t, locale } = useI18n()
const { messageFor } = useErrorMessage()
const auth = useAuthStore()
const isAdmin = computed(() => auth.hasRole('ADMIN'))

const templates = ref<TemplateSummary[]>([])
const templateId = ref<number | null>(null)
const rows = ref<KpiThreshold[]>([])
const loading = ref(false)
const failure = ref<unknown>(null)
/** Kept as a key, translated when shown, so a language switch changes it too. */
const notice = ref<{ key: string; params?: Record<string, number> } | null>(null)

const editing = ref<KpiThreshold | null>(null)
const editOpen = ref(false)
const removing = ref<KpiThreshold | null>(null)
const removeOpen = ref(false)
const removeBusy = ref(false)

const name = (en: string, ar: string) => (locale.value === 'ar' ? ar : en)
const templateOptions = computed(() =>
  templates.value.map((tpl) => ({ id: tpl.id, label: name(tpl.nameEn, tpl.nameAr) })),
)

onMounted(async () => {
  try {
    templates.value = await templatesApi.list()
    const last = Number(localStorage.getItem(LAST_TEMPLATE_KEY))
    templateId.value = templates.value.some((tpl) => tpl.id === last)
      ? last
      : (templates.value[0]?.id ?? null)
  } catch (error) {
    failure.value = error
  }
})

watch(templateId, () => {
  notice.value = null
  void load()
})

async function load() {
  if (templateId.value === null) return
  loading.value = true
  failure.value = null
  try {
    rows.value = await thresholdsApi.list(templateId.value)
  } catch (error) {
    failure.value = error
  } finally {
    loading.value = false
  }
}

function edit(row: KpiThreshold) {
  editing.value = row
  editOpen.value = true
}

function onSaved(saved: ThresholdSaved) {
  notice.value = {
    key: 'thresholds.recalculated',
    params: { warnings: saved.recalculated.warning, critical: saved.recalculated.critical },
  }
  void load()
}

function askRemove(row: KpiThreshold) {
  removing.value = row
  removeOpen.value = true
}

async function remove() {
  if (!removing.value) return
  removeBusy.value = true
  try {
    await thresholdsApi.remove(removing.value.kpiId)
    notice.value = { key: 'thresholds.removed' }
    removeOpen.value = false
    await load()
  } catch (error) {
    failure.value = error
    removeOpen.value = false
  } finally {
    removeBusy.value = false
  }
}
</script>

<template>
  <section class="flex flex-col gap-4 max-w-5xl">
    <h1 class="text-2xl font-semibold m-0">{{ t('thresholds.title') }}</h1>
    <p class="m-0 text-muted-color">{{ t('thresholds.explain') }}</p>

    <Message
      v-if="templates.length === 0 && !failure && !loading"
      severity="info"
      data-test="no-templates"
    >
      {{ t('thresholds.noTemplates') }}
    </Message>
    <label v-else class="flex flex-col gap-1 max-w-xs">
      <span class="font-medium">{{ t('thresholds.template') }}</span>
      <Select
        v-model="templateId"
        :options="templateOptions"
        option-label="label"
        option-value="id"
        data-test="template"
      />
    </label>

    <Message v-if="failure" severity="error" role="alert" data-test="error">{{
      messageFor(failure)
    }}</Message>
    <Message v-if="notice" severity="success" role="status" data-test="saved">{{
      t(notice.key, notice.params ?? {})
    }}</Message>

    <DataTable :value="rows" :loading="loading" data-key="kpiId" data-test="table">
      <template #empty>{{ t('thresholds.noKpis') }}</template>
      <Column :header="t('thresholds.kpi')">
        <template #body="{ data }">
          <bdi>{{ name(data.nameEn, data.nameAr) }}</bdi>
        </template>
      </Column>
      <Column :header="t('thresholds.unit')">
        <template #body="{ data }"
          ><span dir="ltr">{{ data.unit ?? '' }}</span></template
        >
      </Column>
      <Column :header="t('thresholds.directionLabel')">
        <template #body="{ data }">
          <span v-if="data.threshold">{{
            t(`thresholds.direction.${data.threshold.direction}`)
          }}</span>
          <span v-else class="text-muted-color">{{ t('thresholds.none') }}</span>
        </template>
      </Column>
      <Column :header="t('thresholds.warning')">
        <template #body="{ data }">
          <span v-if="data.threshold" dir="ltr">{{
            formatValue(data.threshold.warningValue, data.unit, locale)
          }}</span>
        </template>
      </Column>
      <Column :header="t('thresholds.critical')">
        <template #body="{ data }">
          <span v-if="data.threshold" dir="ltr">{{
            formatValue(data.threshold.criticalValue, data.unit, locale)
          }}</span>
        </template>
      </Column>
      <Column v-if="isAdmin">
        <template #body="{ data }">
          <div class="flex gap-2 justify-end">
            <Button
              :label="data.threshold ? t('thresholds.edit') : t('thresholds.set')"
              icon="pi pi-pencil"
              size="small"
              severity="secondary"
              data-test="edit"
              @click="edit(data)"
            />
            <Button
              v-if="data.threshold"
              :label="t('thresholds.remove')"
              icon="pi pi-trash"
              size="small"
              severity="danger"
              text
              data-test="remove"
              @click="askRemove(data)"
            />
          </div>
        </template>
      </Column>
    </DataTable>

    <ThresholdDialog v-model:visible="editOpen" :kpi="editing" @saved="onSaved" />

    <Dialog
      v-model:visible="removeOpen"
      modal
      :header="removing ? name(removing.nameEn, removing.nameAr) : ''"
      :style="{ width: '28rem' }"
    >
      <p class="mt-0" data-test="remove-confirm">{{ t('thresholds.removeConfirm') }}</p>
      <div class="flex justify-end gap-2">
        <Button :label="t('common.cancel')" severity="secondary" @click="removeOpen = false" />
        <Button
          :label="t('thresholds.remove')"
          severity="danger"
          :loading="removeBusy"
          data-test="remove-yes"
          @click="remove"
        />
      </div>
    </Dialog>
  </section>
</template>
