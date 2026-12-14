export interface CatalogItemSummary {
  id: string;
  title: string;
  categoryId: string;
  categorySlug: string;
  categoryName: string;
  releaseYear: number | null;
  active: boolean;
  tags: string[];
  createdAt: string;
  updatedAt: string;
}

export interface CatalogPage {
  content: CatalogItemSummary[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface Category {
  id: string;
  slug: string;
  name: string;
  description: string | null;
}

export interface CatalogQuery {
  page?: number;
  size?: number;
  sort?: string;
  q?: string;
  category?: string;
  tag?: string;
  active?: boolean;
}

function buildQueryString(query: CatalogQuery): string {
  const params = new URLSearchParams();

  if (query.page !== undefined) params.set('page', String(query.page));
  if (query.size !== undefined) params.set('size', String(query.size));
  if (query.sort) params.set('sort', query.sort);
  if (query.q) params.set('q', query.q);
  if (query.category) params.set('category', query.category);
  if (query.tag) params.set('tag', query.tag);
  if (query.active !== undefined) params.set('active', String(query.active));

  const value = params.toString();
  return value ? `?${value}` : '';
}

async function getJson<T>(path: string, signal?: AbortSignal): Promise<T> {
  const response = await fetch(path, {
    signal,
    headers: { Accept: 'application/json' },
  });

  if (!response.ok) {
    throw new Error(`Request failed with status ${response.status}`);
  }

  return (await response.json()) as T;
}

/** Read one page of the read-only catalog. */
export function fetchCatalog(
  query: CatalogQuery = {},
  signal?: AbortSignal,
): Promise<CatalogPage> {
  return getJson<CatalogPage>(`/api/v1/catalog${buildQueryString(query)}`, signal);
}

/** Read the catalog category reference data. */
export function fetchCategories(signal?: AbortSignal): Promise<Category[]> {
  return getJson<Category[]>('/api/v1/catalog/categories', signal);
}
