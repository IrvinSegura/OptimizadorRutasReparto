// Builds the bodies of file uploads

export function importForm(file: File): FormData {
  const form = new FormData()
  form.append('file', file)
  return form
}
