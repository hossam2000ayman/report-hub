<script setup lang="ts">
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import InputText from 'primevue/inputtext'

/**
 * A password field with a show/hide toggle (H4 accessibility pass). PrimeVue's Password puts
 * aria-haspopup / aria-expanded on the input even without its strength popup, which is invalid for a
 * textbox. This is a plain input plus a real toggle button (aria-pressed, labelled in both
 * languages); the toggle sits at the inline end, so it flips in Arabic.
 */
const model = defineModel<string>({ required: true })
defineProps<{ inputId: string; autocomplete: string; invalid?: boolean; required?: boolean }>()
const { t } = useI18n()
const shown = ref(false)
</script>

<template>
  <div class="relative">
    <InputText
      :id="inputId"
      v-model="model"
      :type="shown ? 'text' : 'password'"
      :autocomplete="autocomplete"
      :invalid="invalid"
      :required="required"
      :aria-invalid="invalid || undefined"
      class="w-full pe-10"
      spellcheck="false"
    />
    <button
      type="button"
      class="absolute inset-y-0 end-0 px-3 flex items-center text-muted-color bg-transparent border-0 cursor-pointer"
      :aria-pressed="shown"
      :aria-label="shown ? t('password.hide') : t('password.show')"
      :aria-controls="inputId"
      data-test="toggle-password"
      @click="shown = !shown"
    >
      <i :class="shown ? 'pi pi-eye-slash' : 'pi pi-eye'" aria-hidden="true" />
    </button>
  </div>
</template>
