import { reactive, ref } from 'vue';
import { api, type Row } from './api';

export type PageInfo = { page: number; size: number; total: number };
export type PageResult = PageInfo & { items: Row[]; counts: Record<string, number>; extra: Row };

export function pageNumbers(page: number, last: number) {
  if (last <= 7) return Array.from({ length: last }, (_, i) => i + 1);
  if (page <= 4) return [1, 2, 3, 4, 5, 0, last];
  if (page >= last - 3) return [1, 0, last - 4, last - 3, last - 2, last - 1, last];
  return [1, 0, page - 1, page, page + 1, 0, last];
}

export function usePages() {
  const result = reactive<PageResult>({
    page: 1,
    size: 10,
    total: 0,
    items: [],
    counts: {},
    extra: {},
  });
  const loading = ref(false);
  const failed = ref(false);
  let request = 0;
  async function fetchPage(
    path: string,
    filters: Record<string, string | number> = {},
    page = result.page,
    size = result.size,
  ) {
    const id = ++request;
    loading.value = true;
    failed.value = false;
    try {
      const data = await api<PageResult>(pageUrl(path, filters, page, size));
      if (id !== request) return false;
      Object.assign(result, data);
      return true;
    } catch (e) {
      if (id === request) {
        failed.value = true;
        throw e;
      }
      return false;
    } finally {
      if (id === request) loading.value = false;
    }
  }
  return { result, loading, failed, fetchPage };
}
export function pageUrl(
  path: string,
  filters: Record<string, string | number>,
  page: number,
  size: number,
) {
  const params = new URLSearchParams({ page: String(page), size: String(size) });
  for (const [key, value] of Object.entries(filters)) if (value !== '') params.set(key, String(value));
  return path + '?' + params;
}
