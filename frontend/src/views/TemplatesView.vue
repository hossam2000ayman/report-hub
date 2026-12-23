<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { useI18n } from 'vue-i18n'
import Button from 'primevue/button'
import Column from 'primevue/column'
import DataTable from 'primevue/datatable'
import Message from 'primevue/message'
import Skeleton from 'primevue/skeleton'
import Tag from 'primevue/tag'
import { templatesApi, type TemplateSummary } from '@/api/templates'
import { useAuthStore } from '@/stores/auth'
import { useErrorMessage } from '@/composables/useErrorMessage'

const { t, locale } = useI18n()
const auth = useAuthStore()
const { messageFor } = useErrorMessage()

const templates = ref<TemplateSummary[]>([])
const loading = ref(true)
const error = ref<unknown>(null)

const nameOf = (template: TemplateSummary) =>
  locale.value === 'ar' ? template.nameAr : template.nameEn

onMounted(async () => {
  try {
    templates.value = await templatesApi.list()
  } catch (failure) {
    error.value = failure
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <section class="flex flex-col gap-4">
    <div class="flex flex-wrap items-center justify-between gap-4">
      <h1 class="text-2xl font-semibold m-0">{{ t('templates.title') }}</h1>
      <RouterLink v-if="auth.hasRole('ADMIN')" to="/templates/new" data-test="create">
        <Button :label="t('templates.create')" icon="pi pi-plus" tabindex="-1" />
      </RouterLink>
    </div>

    <Message v-if="error" severity="error" role="alert" data-test="error">
      {{ messageFor(error) }}
    </Message>

    <div v-if="loading" class="flex flex-col gap-2" data-test="loading">
      <Skeleton v-for="row in 3" :key="row" height="2.5rem" />
    </div>
    <p v-else-if="!error && templates.length === 0" class="text-muted-color" data-test="empty">
      {{ t('templates.empty') }}
    </p>
    <DataTable v-else-if="!error" :value="templates" data-key="id" data-test="table">
      <Column :header="t('templates.name')">
        <template #body="{ data }">
          <span data-test="name">{{ nameOf(data) }}</span>
          <Tag
            v-if="data.locked"
            :value="t('templates.locked')"
            severity="secondary"
            icon="pi pi-lock"
            class="ms-2"
            data-test="locked"
          />
        </template>
      </Column>
      <Column field="columnCount" :header="t('templates.columns')" />
      <Column field="kpiCount" :header="t('templates.kpis')" />
      <Column :header="t('templates.sites')">
        <template #body="{ data }">{{ data.siteIds.length }}</template>
      </Column>
      <Column :header="t('users.actions')">
        <template #body="{ data }">
          <div class="flex flex-wrap items-center gap-2">
            <!-- Plain links: the browser downloads with the session cookie (same origin). -->
            <a
              :href="templatesApi.excelUrl(data.id, 'en')"
              class="text-primary text-sm"
              download
              data-test="download-en"
            >
              <i class="pi pi-download me-1" aria-hidden="true" />{{ t('templates.downloadEn') }}
            </a>
            <a
              :href="templatesApi.excelUrl(data.id, 'ar')"
              class="text-primary text-sm"
              download
              data-test="download-ar"
            >
              <i class="pi pi-download me-1" aria-hidden="true" />{{ t('templates.downloadAr') }}
            </a>
            <RouterLink
              v-if="auth.hasRole('ADMIN')"
              :to="`/templates/${data.id}/edit`"
              :aria-label="t('templates.edit')"
              data-test="edit"
            >
              <Button icon="pi pi-pencil" text size="small" tabindex="-1" />
            </RouterLink>
          </div>
        </template>
      </Column>
    </DataTable>
  </section>
</template>
