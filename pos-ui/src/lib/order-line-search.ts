export interface SearchableOrderLine {
  productId?: string | number | null;
  productName?: string | null;
  supplierCode?: string | null;
}

function plainText(value: string): string {
  return value
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLocaleLowerCase();
}

/** Product label shared by the order-detail table, search and receive panel. */
export function orderLineLabel(line: Pick<SearchableOrderLine, "productName" | "productId">): string {
  const name = line.productName?.trim();
  if (name) return name;
  const id = line.productId === null || line.productId === undefined ? "" : String(line.productId).trim();
  return id ? `Product ${id}` : "Product —";
}

function searchTokens(query: string): string[] {
  const normalized = plainText(query).trim();
  return normalized ? normalized.split(/\s+/) : [];
}

/** True when the query has at least one non-whitespace search term. */
export function hasOrderLineSearch(query: string): boolean {
  return searchTokens(query).length > 0;
}

/**
 * Filter the line items of a single order in the browser. Every search term
 * must match the product name, supplier code or product ID (in any order);
 * matching is case-insensitive, diacritic-insensitive and treats punctuation
 * and SQL wildcard characters literally.
 */
export function filterOrderLines<T extends SearchableOrderLine>(lines: readonly T[], query: string): T[] {
  const tokens = searchTokens(query);
  if (!tokens.length) return [...lines];
  return lines.filter((line) => {
    const haystack = plainText([
      orderLineLabel(line),
      line.supplierCode ?? "",
      line.productId === null || line.productId === undefined ? "" : String(line.productId),
    ].join(" "));
    return tokens.every((token) => haystack.includes(token));
  });
}
