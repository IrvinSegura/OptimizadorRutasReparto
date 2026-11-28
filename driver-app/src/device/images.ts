// Phone cameras take 3 to 12 MB photos; a delivery proof reads fine at a fraction of that, and the server takes up
// to 4 MB. Shrinking on the phone also makes the upload work on a weak signal.

const MAX_SIDE = 1600
const QUALITY = 0.72

export async function compressPhoto(file: File): Promise<Blob> {
  const bitmap = await createImageBitmap(file)
  const scale = Math.min(1, MAX_SIDE / Math.max(bitmap.width, bitmap.height))
  const canvas = document.createElement('canvas')
  canvas.width = Math.round(bitmap.width * scale)
  canvas.height = Math.round(bitmap.height * scale)
  canvas.getContext('2d')!.drawImage(bitmap, 0, 0, canvas.width, canvas.height)
  bitmap.close()
  return canvasBlob(canvas, 'image/jpeg', QUALITY)
}

export function canvasBlob(canvas: HTMLCanvasElement, type: string, quality?: number): Promise<Blob> {
  return new Promise((resolve, reject) =>
    canvas.toBlob((blob) => (blob ? resolve(blob) : reject(new Error('No se pudo guardar la imagen'))), type, quality),
  )
}
