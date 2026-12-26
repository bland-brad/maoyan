export async function api<T>(path: string): Promise<T> {
  const response = await fetch(path, { cache: 'no-store' })

  if (!response.ok) {
    throw new Error('请求失败，HTTP ' + response.status)
  }

  const data: T = await response.json()

  return data
}
