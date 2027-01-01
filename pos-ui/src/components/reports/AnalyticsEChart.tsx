"use client";

import { useEffect, useRef } from "react";
import type { EChartsCoreOption, EChartsType } from "echarts/core";

/**
 * Thin ECharts adapter. It accepts only option data we build from the versioned
 * analytics contract; no backend string is passed as executable JS or HTML.
 */
export function AnalyticsEChart({
  option,
  ariaLabel,
  className = "h-[320px] w-full",
}: {
  option: EChartsCoreOption;
  ariaLabel: string;
  className?: string;
}) {
  const elementRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const element = elementRef.current;
    if (!element) return;
    let cancelled = false;
    let instance: EChartsType | null = null;
    let observer: ResizeObserver | null = null;

    void (async () => {
      const [core, charts, components, renderers] = await Promise.all([
        import("echarts/core"),
        import("echarts/charts"),
        import("echarts/components"),
        import("echarts/renderers"),
      ]);
      if (cancelled) return;
      core.use([
        charts.LineChart,
        charts.BarChart,
        components.GridComponent,
        components.TooltipComponent,
        components.LegendComponent,
        components.AriaComponent,
        renderers.CanvasRenderer,
      ]);
      instance = core.init(element, undefined, { renderer: "canvas" });
      instance.setOption(option, { notMerge: true });
      observer = new ResizeObserver(() => instance?.resize());
      observer.observe(element);
    })().catch(() => {
      // The renderer always keeps its table alternative available if the chart fails.
    });

    return () => {
      cancelled = true;
      observer?.disconnect();
      instance?.dispose();
    };
  }, [option]);

  return <div ref={elementRef} role="img" aria-label={ariaLabel} className={className} />;
}
