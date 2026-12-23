import { api, unwrap } from './client'
import type { components } from './schema'

export type TemplateSummary = components['schemas']['TemplateSummary']
export type Template = components['schemas']['Template']
export type TemplateInput = components['schemas']['TemplateInput']
export type TemplateColumn = components['schemas']['TemplateColumn']
export type KpiDefinition = components['schemas']['KpiDefinition']
export type ColumnType = components['schemas']['ColumnType']
export type Aggregation = components['schemas']['Aggregation']
export type CompareOp = components['schemas']['CompareOp']

/** Dataset templates (contract tag `templates`): everyone reads, admins create and change. */
export const templatesApi = {
  list: () => unwrap(api.GET('/templates')),
  get: (templateId: number) =>
    unwrap(api.GET('/templates/{templateId}', { params: { path: { templateId } } })),
  create: (body: TemplateInput) => unwrap(api.POST('/templates', { body })),
  update: (templateId: number, body: TemplateInput) =>
    unwrap(api.PUT('/templates/{templateId}', { params: { path: { templateId } }, body })),
  /** Same-origin link: the session cookie goes along, the server sends the file name. */
  excelUrl: (templateId: number, lang: 'en' | 'ar') =>
    `/api/templates/${templateId}/excel-template?lang=${lang}`,
}
