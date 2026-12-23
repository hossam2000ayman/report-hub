import { use } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { BarChart, LineChart } from 'echarts/charts'
import { GridComponent, MarkLineComponent, TooltipComponent } from 'echarts/components'

/** ADR-006: only the ECharts parts the dashboard uses, so the bundle stays small (tree-shaking). */
use([CanvasRenderer, LineChart, BarChart, GridComponent, TooltipComponent, MarkLineComponent])
