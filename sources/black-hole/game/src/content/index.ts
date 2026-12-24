import facts from './facts.json';
import secrets from './secrets.json';
import missions from './missions.json';
import type { Start } from '../sim';

export type Kind = 'known' | 'predicted' | 'made-up';
export const KIND: Record<Kind, string> = { known: 'Known', predicted: 'Predicted', 'made-up': 'Made up for the game' };
export interface Fact { title: string; text: string; more: string; kind: Kind }
export interface Secret { title: string; text: string; hint: string }
/** Every part must be true at once. `hold` asks for that many seconds in a row. */
export interface Goal {
  turned?: number; gates?: number; camera?: number; rewound?: number; line?: number; lookHole?: number; below?: number; above?: number;
  gain?: number; riding?: boolean; rode?: number; bend?: number; loops?: number; inside?: boolean; lookOut?: number; dead?: boolean;
  orDead?: boolean; ending?: boolean; hold?: number;
}
export interface Step { title: string; text: string; until: Goal; fact?: string; hints?: string[]; meter?: 'line' | 'gain' | 'rode' }
export interface Mission {
  id: string; title: string; tag: string; icon: string; kind: 'flight' | 'furnace' | 'lab' | 'endings';
  brief: { do: string; happens: string; minutes: number; done: string }; start?: Start; aim?: boolean; steps: Step[]; teaches?: string[];
}
export const FACTS = facts as Record<string, Fact>;
export const SECRETS = secrets as Record<string, Secret>;
export const MISSIONS = missions as unknown as Mission[];
export const factsOf = (m: Mission) => [...m.steps.flatMap(s => s.fact ?? []), ...(m.teaches ?? [])];
