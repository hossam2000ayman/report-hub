/**
 * The file name a server sent in `Content-Disposition` (spec F6 §5). Only the last path part is
 * kept, so a header can never point the save dialog at another folder.
 */
export function fileNameFrom(header: string | null, fallback = 'report.pdf'): string {
  if (!header) return fallback
  const encoded = /filename\*=UTF-8''([^;]+)/i.exec(header)
  const plain = /filename="([^"]+)"/i.exec(header) ?? /filename=([^;]+)/i.exec(header)
  let name: string | undefined
  try {
    name = encoded ? decodeURIComponent(encoded[1]!.trim()) : plain?.[1]?.trim()
  } catch {
    name = plain?.[1]?.trim()
  }
  const last = name?.split(/[\\/]/).pop()?.trim()
  return last ? last : fallback
}

/** Saves a blob through a temporary link (the PDF never leaves the browser's memory otherwise). */
export function saveBlob(blob: Blob, fileName: string): void {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
  link.rel = 'noopener'
  document.body.appendChild(link)
  try {
    link.click()
  } finally {
    link.remove()
    URL.revokeObjectURL(url)
  }
}
