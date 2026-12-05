const numbers = new Intl.NumberFormat('en')
const dates = new Intl.DateTimeFormat('en', { dateStyle: 'medium', timeStyle: 'short' })

export const count = (value: number) => numbers.format(value)
export const date = (value: string) => dates.format(new Date(value))

export function words(value: string) {
  return value.toLowerCase().replaceAll('_', ' ').replace(/^./, (letter) => letter.toUpperCase())
}

const languageNames: Record<string, string> = {
  CSS: 'CSS', CPP: 'C++', CSHARP: 'C#', HTML: 'HTML',
  JAVASCRIPT: 'JavaScript', SQL: 'SQL', TYPESCRIPT: 'TypeScript',
}

export function languageName(value: string) {
  return languageNames[value] ?? words(value)
}

export function repositoryName(url: string) {
  return new URL(url).pathname.replace(/^\/+|\/+$/g, '').replace(/\.git$/, '')
}
