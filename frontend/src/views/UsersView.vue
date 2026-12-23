<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import Button from 'primevue/button'
import Column from 'primevue/column'
import DataTable, { type DataTablePageEvent, type DataTableSortEvent } from 'primevue/datatable'
import Message from 'primevue/message'
import Skeleton from 'primevue/skeleton'
import Tag from 'primevue/tag'
import UserDialog from '@/components/users/UserDialog.vue'
import ResetPasswordDialog from '@/components/users/ResetPasswordDialog.vue'
import { sitesApi, usersApi, type Site, type User } from '@/api/users'
import { useAuthStore } from '@/stores/auth'
import { useErrorMessage } from '@/composables/useErrorMessage'

const PAGE_SIZE = 20
const SORTABLE = ['displayName', 'email', 'createdAt'] // the server's allow-list (UserSort)

const { t, locale } = useI18n()
const auth = useAuthStore()
const { messageFor } = useErrorMessage()

const users = ref<User[]>([])
const total = ref(0)
const first = ref(0)
const sortField = ref('displayName')
const sortOrder = ref<1 | -1>(1)
const loading = ref(true)
const loaded = ref(false)
const error = ref<unknown>(null)
/** A message key, translated when shown, so it follows a language switch. */
const notice = ref<{ key: string; params?: Record<string, unknown> } | null>(null)
const sites = ref<Site[]>([])

const dialogOpen = ref(false)
const editing = ref<User | null>(null)
const resetOpen = ref(false)
const resetting = ref<User | null>(null)

const sitesById = computed(() => new Map(sites.value.map((site) => [site.id, site])))
const dateFormat = computed(
  () =>
    new Intl.DateTimeFormat(locale.value === 'ar' ? 'ar-EG-u-nu-latn' : 'en-GB', {
      dateStyle: 'medium',
    }),
)

function siteNames(user: User): string {
  return user.siteIds
    .map((id) => sitesById.value.get(id))
    .filter((site): site is Site => site !== undefined)
    .map((site) => site.code)
    .join(', ')
}

async function load(): Promise<void> {
  loading.value = true
  error.value = null
  try {
    const page = await usersApi.list(
      first.value / PAGE_SIZE,
      PAGE_SIZE,
      `${sortField.value},${sortOrder.value === 1 ? 'asc' : 'desc'}`,
    )
    users.value = page.items
    total.value = page.totalItems
    loaded.value = true
  } catch (failure) {
    error.value = failure
  } finally {
    loading.value = false
  }
}

function onPage(event: DataTablePageEvent): void {
  first.value = event.first
  void load()
}

function onSort(event: DataTableSortEvent): void {
  const field = typeof event.sortField === 'string' ? event.sortField : ''
  sortField.value = SORTABLE.includes(field) ? field : 'displayName'
  sortOrder.value = event.sortOrder === -1 ? -1 : 1
  first.value = 0
  void load()
}

function openCreate(): void {
  editing.value = null
  dialogOpen.value = true
}

function openEdit(user: User): void {
  editing.value = user
  dialogOpen.value = true
}

function openReset(user: User): void {
  resetting.value = user
  resetOpen.value = true
}

function onSaved(user: User, temporaryPassword: string | null): void {
  notice.value = {
    key: temporaryPassword ? 'users.created' : 'users.saved',
    params: { name: user.displayName },
  }
  void load()
}

onMounted(async () => {
  await Promise.all([
    load(),
    sitesApi
      .list()
      .then((list) => (sites.value = list))
      .catch(() => (sites.value = [])), // the table still works without site names
  ])
})
</script>

<template>
  <section class="flex flex-col gap-4">
    <div class="flex items-center justify-between gap-4">
      <h1 class="text-2xl font-semibold m-0">{{ t('users.title') }}</h1>
      <Button :label="t('users.create')" icon="pi pi-plus" data-test="create" @click="openCreate" />
    </div>

    <Message v-if="notice" severity="success" closable data-test="notice" @close="notice = null">
      {{ t(notice.key, notice.params ?? {}) }}
    </Message>
    <Message v-if="error" severity="error" role="alert" data-test="error">{{
      messageFor(error)
    }}</Message>

    <div v-if="!loaded && loading" class="flex flex-col gap-2" data-test="loading">
      <Skeleton v-for="row in 5" :key="row" height="2.5rem" />
    </div>
    <p v-else-if="loaded && total === 0" class="text-muted-color" data-test="empty">
      {{ t('users.empty') }}
    </p>

    <DataTable
      v-else-if="loaded"
      :value="users"
      data-key="id"
      lazy
      paginator
      :rows="PAGE_SIZE"
      :first="first"
      :total-records="total"
      :loading="loading"
      :sort-field="sortField"
      :sort-order="sortOrder"
      data-test="table"
      @page="onPage"
      @sort="onSort"
    >
      <Column field="displayName" :header="t('users.displayName')" sortable />
      <Column field="email" :header="t('auth.email')" sortable>
        <template #body="{ data }">
          <span dir="ltr">{{ data.email }}</span>
        </template>
      </Column>
      <Column :header="t('users.role')">
        <template #body="{ data }">{{ t(`roles.${data.role}`) }}</template>
      </Column>
      <Column :header="t('users.sites')">
        <template #body="{ data }">
          <span v-if="data.role === 'ADMIN'" class="text-muted-color">{{
            t('users.allSites')
          }}</span>
          <span v-else dir="ltr" data-test="site-codes">
            {{ data.siteIds.length
            }}<template v-if="data.siteIds.length"> · {{ siteNames(data) }}</template>
          </span>
        </template>
      </Column>
      <Column :header="t('users.active')">
        <template #body="{ data }">
          <Tag
            :value="data.active ? t('users.activeYes') : t('users.activeNo')"
            :severity="data.active ? 'success' : 'secondary'"
          />
        </template>
      </Column>
      <Column field="createdAt" :header="t('users.createdAt')" sortable>
        <template #body="{ data }">{{ dateFormat.format(new Date(data.createdAt)) }}</template>
      </Column>
      <Column :header="t('users.actions')">
        <template #body="{ data }">
          <div class="flex gap-1">
            <Button
              icon="pi pi-pencil"
              text
              size="small"
              :aria-label="t('users.edit')"
              data-test="edit"
              @click="openEdit(data)"
            />
            <Button
              icon="pi pi-key"
              text
              size="small"
              :aria-label="t('users.resetPassword')"
              :disabled="data.id === auth.me?.id"
              data-test="reset"
              @click="openReset(data)"
            />
          </div>
        </template>
      </Column>
    </DataTable>

    <UserDialog
      v-model:visible="dialogOpen"
      :user="editing"
      :sites="sites"
      :self-id="auth.me?.id ?? -1"
      @saved="onSaved"
    />
    <ResetPasswordDialog v-model:visible="resetOpen" :user="resetting" />
  </section>
</template>
