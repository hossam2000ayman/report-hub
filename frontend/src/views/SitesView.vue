<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import Button from 'primevue/button'
import Column from 'primevue/column'
import DataTable from 'primevue/datatable'
import Message from 'primevue/message'
import Skeleton from 'primevue/skeleton'
import Tag from 'primevue/tag'
import ToggleSwitch from 'primevue/toggleswitch'
import SiteDialog from '@/components/sites/SiteDialog.vue'
import { sitesAdminApi, type Site } from '@/api/sites'
import { useErrorMessage } from '@/composables/useErrorMessage'

const { t, locale } = useI18n()
const { messageFor } = useErrorMessage()

const sites = ref<Site[]>([])
const loading = ref(true)
const error = ref<unknown>(null)
/** A message key, translated when shown, so it follows a language switch. */
const notice = ref<{ key: string; params?: Record<string, unknown> } | null>(null)
const showInactive = ref(false)
const dialogOpen = ref(false)
const editing = ref<Site | null>(null)

// Small list (one company): load all once, filter here; the server already sorts by code.
const shown = computed(() => sites.value.filter((site) => showInactive.value || site.active))
const nameOf = (site: Site) => (locale.value === 'ar' ? site.nameAr : site.nameEn)

async function load(): Promise<void> {
  loading.value = true
  error.value = null
  try {
    sites.value = await sitesAdminApi.list()
  } catch (failure) {
    error.value = failure
  } finally {
    loading.value = false
  }
}

function openCreate(): void {
  editing.value = null
  dialogOpen.value = true
}

function openEdit(site: Site): void {
  editing.value = site
  dialogOpen.value = true
}

function onSaved(site: Site): void {
  notice.value = { key: 'sites.saved', params: { code: site.code } }
  void load()
}

onMounted(load)
</script>

<template>
  <section class="flex flex-col gap-4">
    <div class="flex flex-wrap items-center justify-between gap-4">
      <h1 class="text-2xl font-semibold m-0">{{ t('sites.title') }}</h1>
      <div class="flex items-center gap-4">
        <label class="flex items-center gap-2 text-sm">
          <ToggleSwitch v-model="showInactive" data-test="show-inactive" />
          {{ t('sites.showInactive') }}
        </label>
        <Button
          :label="t('sites.create')"
          icon="pi pi-plus"
          data-test="create"
          @click="openCreate"
        />
      </div>
    </div>

    <Message v-if="notice" severity="success" closable data-test="notice" @close="notice = null">
      {{ t(notice.key, notice.params ?? {}) }}
    </Message>
    <Message v-if="error" severity="error" role="alert" data-test="error">{{
      messageFor(error)
    }}</Message>

    <div v-if="loading && sites.length === 0" class="flex flex-col gap-2" data-test="loading">
      <Skeleton v-for="row in 4" :key="row" height="2.5rem" />
    </div>
    <p v-else-if="!error && sites.length === 0" class="text-muted-color" data-test="empty">
      {{ t('sites.empty') }}
    </p>
    <DataTable v-else-if="!error" :value="shown" data-key="id" data-test="table">
      <Column :header="t('sites.code')">
        <template #body="{ data }">
          <span dir="ltr" class="font-mono" data-test="code">{{ data.code }}</span>
        </template>
      </Column>
      <Column :header="t('sites.name')">
        <template #body="{ data }">{{ nameOf(data) }}</template>
      </Column>
      <Column field="city" :header="t('sites.city')" />
      <Column :header="t('sites.status')">
        <template #body="{ data }">
          <Tag
            :value="data.active ? t('sites.active') : t('sites.inactive')"
            :severity="data.active ? 'success' : 'secondary'"
          />
        </template>
      </Column>
      <Column :header="t('users.actions')">
        <template #body="{ data }">
          <Button
            icon="pi pi-pencil"
            text
            size="small"
            :aria-label="t('sites.edit')"
            data-test="edit"
            @click="openEdit(data)"
          />
        </template>
      </Column>
    </DataTable>

    <SiteDialog v-model:visible="dialogOpen" :site="editing" @saved="onSaved" />
  </section>
</template>
