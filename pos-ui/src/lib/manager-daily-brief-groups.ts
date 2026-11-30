import type { AiManagerDailyBriefCard } from "./api";

export interface AiManagerDailyBriefGroup {
  type: string;
  cards: AiManagerDailyBriefCard[];
}

export function groupManagerDailyBriefCards(cards: AiManagerDailyBriefCard[]): AiManagerDailyBriefGroup[] {
  const groups = new Map<string, AiManagerDailyBriefCard[]>();
  for (const card of cards) {
    const group = groups.get(card.type) ?? [];
    group.push(card);
    groups.set(card.type, group);
  }
  return [...groups].map(([type, groupedCards]) => ({ type, cards: groupedCards }));
}
