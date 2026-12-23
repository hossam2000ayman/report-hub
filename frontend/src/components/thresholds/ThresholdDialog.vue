<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import Button from 'primevue/button'
import Dialog from 'primevue/dialog'
import InputNumber from 'primevue/inputnumber'
import Message from 'primevue/message'
import SelectButton from 'primevue/selectbutton'
import { thresholdsApi, type KpiThreshold, type ThresholdSaved } from '@/api/thresholds'
import { useErrorMessage } from '@/composables/useErrorMessage'
import { comparator, orderProblem, type Direction } from '@/utils/thresholds'
import { formatValue } from '@/utils/numbers'

/** Spec F7 §4: set one KPI's warning and critical limits, with a live sentence. */
defineOptions({ name: 'ThresholdDialog' })
const props = defineProps<{ kpi: KpiThreshold | null }>()
const visible = defineModel<boolean>('visible', { required: true })
const emit = defineEmits<{ saved: [saved: ThresholdSaved] }>()

const { t, locale } = useI18n()
const { messageFor, fieldMessage } = useErrorMessage()

const direction = ref<Direction>('ABOVE')
const warning = ref<number | null>(null)
const critical = ref<number | null>(null)
const saving = ref(false)
const failure = ref<unknown>(null)
const touched = ref(false)

const directions = computed(() =>
  (['ABOVE', 'BELOW'] as const).map((d) => ({ value: d, label: t(`thresholds.direction.${d}`) })),
)
const kpiName = computed(() =>
  props.kpi ? (locale.value === 'ar' ? props.kpi.nameAr : props.kpi.nameEn) : '',
)
const problem = computed(() => orderProblem(direction.value, warning.value, critical.value))
const limit = (value: number) =>
  `${comparator(direction.value)} ${formatValue(value, props.kpi?.unit, locale.value)}`

const criticalError = computed(
  () =>
    fieldMessage(failure.value, 'criticalValue') ??
    (touched.value && problem.value === 'WRONG_ORDER' ? t('fieldErrors.WRONG_ORDER') : undefined),
)
const generalError = computed(() =>
  failure.value && !fieldMessage(failure.value, 'criticalValue') ? messageFor(failure.value) : null,
)

watch(visible, (open) => {
  if (open && props.kpi) {
    failure.value = null
    touched.value = false
    direction.value = props.kpi.threshold?.direction ?? 'ABOVE'
    warning.value = props.kpi.threshold?.warningValue ?? null
    critical.value = props.kpi.threshold?.criticalValue ?? null
  }
})

/** For tests and keyboard-free filling. */
function fill(d: Direction, w: number | null, c: number | null) {
  direction.value = d
  warning.value = w
  critical.value = c
}
defineExpose({ fill })

async function save() {
  touched.value = true
  if (!props.kpi || problem.value !== null) return
  saving.value = true
  failure.value = null
  try {
    const saved = await thresholdsApi.set(props.kpi.kpiId, {
      direction: direction.value,
      warningValue: warning.value!,
      criticalValue: critical.value!,
    })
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
    :header="kpiName"
    :style="{ width: '32rem' }"
    :breakpoints="{ '640px': '95vw' }"
  >
    <form class="flex flex-col gap-4" @submit.prevent="save">
      <SelectButton
        v-model="direction"
        :options="directions"
        option-label="label"
        option-value="value"
        :allow-empty="false"
        data-test="direction"
      />
      <div class="grid gap-4 sm:grid-cols-2">
        <label class="flex flex-col gap-1">
          <span class="font-medium">{{ t('thresholds.warning') }}</span>
          <InputNumber
            v-model="warning"
            :use-grouping="false"
            :max-fraction-digits="4"
            locale="en-US"
            dir="ltr"
            data-test="warning"
          />
        </label>
        <label class="flex flex-col gap-1">
          <span class="font-medium">{{ t('thresholds.critical') }}</span>
          <InputNumber
            v-model="critical"
            :use-grouping="false"
            :max-fraction-digits="4"
            locale="en-US"
            dir="ltr"
            :invalid="!!criticalError"
            data-test="critical"
          />
          <small v-if="criticalError" class="text-red-600" data-test="critical-error">{{
            criticalError
          }}</small>
        </label>
      </div>
      <p v-if="warning !== null && critical !== null" class="m-0" data-test="sentence">
        <i18n-t keypath="thresholds.sentence" tag="span" scope="global">
          <template #kpi
            ><bdi>{{ kpiName }}</bdi></template
          >
          <template #warning
            ><span dir="ltr">{{ limit(warning) }}</span></template
          >
          <template #critical
            ><span dir="ltr">{{ limit(critical) }}</span></template
          >
        </i18n-t>
      </p>
      <Message v-if="generalError" severity="error" role="alert">{{ generalError }}</Message>
      <div class="flex justify-end gap-2">
        <Button
          type="button"
          :label="t('common.cancel')"
          severity="secondary"
          @click="visible = false"
        />
        <Button
          type="button"
          :label="t('common.save')"
          :loading="saving"
          data-test="save"
          @click="save"
        />
      </div>
    </form>
  </Dialog>
</template>
