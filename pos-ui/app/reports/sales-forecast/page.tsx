import { SalesForecastPage } from "@/components/reports/SalesForecastPage";

type SearchParams = Promise<Record<string, string | string[] | undefined>>;

export default async function SalesForecastReportPage({ searchParams }: { searchParams: SearchParams }) {
  const params = await searchParams;
  const horizon = params.horizon === "28" ? 28 : 7;
  return <SalesForecastPage initialHorizon={horizon} />;
}
