import { CategorySettings, FairteilerVisitMode } from '../../api';

/** {@link CategoryDraft.groupKey} of a category that is offered but counts for nothing. */
export const VOLUNTARY = 'voluntary';

export interface CategoryDraft {
  /** Id of a saved category, or a temporary key for a new one. */
  key: string;
  /** Without a group the category is mandatory once for every newcomer; see also {@link VOLUNTARY}. */
  groupKey: string | null;
  name: string;
  nameEn: string | null;
  nameGws: string | null;
  sameTeacherAllowed: boolean;
  repeatable: boolean;
  online: boolean;
  deleted: boolean;
  /** EinAbs exist in it, so deleting keeps it restorable. */
  inUse: boolean;
}

export interface GroupDraft {
  key: string;
  name: string;
  nameEn: string | null;
  nameGws: string | null;
  requiredCount: number;
}

/** The settings as edited on the page; saved as a whole. */
export interface SettingsDraft {
  mode: FairteilerVisitMode;
  visitKey: string | null;
  groups: GroupDraft[];
  categories: CategoryDraft[];
}

export const MAX_REQUIRED_COUNT = 20;

const NEW_KEY = 'new-';

export function newKey(sequence: number): string {
  return NEW_KEY + sequence;
}

export function isNewKey(key: string): boolean {
  return key.startsWith(NEW_KEY);
}

export function toDraft(settings: CategorySettings): SettingsDraft {
  return {
    mode: settings.fairteilerVisitMode,
    visitKey: settings.fairteilerVisitCategoryKey ?? null,
    groups: settings.groups.map((group) => ({
      key: group.key,
      name: group.name,
      nameEn: group.nameEn ?? null,
      nameGws: group.nameGws ?? null,
      requiredCount: group.requiredCount
    })),
    categories: settings.categories.map((category) => ({
      key: category.key,
      groupKey: category.voluntary ? VOLUNTARY : category.groupKey ?? null,
      name: category.name,
      nameEn: category.nameEn ?? null,
      nameGws: category.nameGws ?? null,
      sameTeacherAllowed: category.sameTeacherAllowed,
      repeatable: category.repeatable,
      online: category.online,
      deleted: category.deleted,
      inUse: category.inUse === true
    }))
  };
}

export function toRequest(draft: SettingsDraft, revision: string): CategorySettings {
  return {
    revision,
    fairteilerVisitMode: draft.mode,
    fairteilerVisitCategoryKey: usesCategory(draft.mode) ? draft.visitKey : null,
    groups: draft.groups,
    categories: draft.categories.map(({ inUse: _inUse, ...category }) => ({
      ...category,
      groupKey: isVoluntary(category) ? null : category.groupKey,
      voluntary: isVoluntary(category)
    }))
  };
}

export function usesCategory(mode: FairteilerVisitMode): boolean {
  return mode === FairteilerVisitMode.OwnCategory || mode === FairteilerVisitMode.Either;
}

export function isVoluntary(category: Pick<CategoryDraft, 'groupKey'>): boolean {
  return category.groupKey === VOLUNTARY;
}

export function activeCategories(draft: SettingsDraft): CategoryDraft[] {
  return draft.categories.filter((category) => !category.deleted);
}

export function membersOf(draft: SettingsDraft, groupKey: string): CategoryDraft[] {
  return activeCategories(draft).filter((category) => category.groupKey === groupKey);
}

/** The category that counts as the Fairteiler visit: without a group and not online. */
export function visitCategory(draft: SettingsDraft): CategoryDraft | null {
  if (!usesCategory(draft.mode)) {
    return null;
  }
  return activeCategories(draft).find((category) => category.key === draft.visitKey && !category.groupKey && !category.online) ?? null;
}

/** Most EinAbs a newcomer can get from these categories: unlimited as soon as one counts more than once. */
export function reach(categories: CategoryDraft[]): number {
  return categories.some((category) => category.repeatable) ? Infinity : categories.length;
}

/** Categories every newcomer does once, without the one for the Fairteiler visit. */
export function mandatoryCategories(draft: SettingsDraft): CategoryDraft[] {
  const visit = visitCategory(draft);
  return activeCategories(draft).filter((category) => !category.groupKey && category.key !== visit?.key);
}

/** EinAbs per newcomer. With "during or own category" a separate visit comes on top. */
export function totalEinAbs(draft: SettingsDraft): number {
  const groups = draft.groups
    .filter((group) => membersOf(draft, group.key).length > 0)
    .reduce((sum, group) => sum + group.requiredCount, 0);
  const ownVisit = draft.mode === FairteilerVisitMode.OwnCategory && visitCategory(draft) ? 1 : 0;
  return groups + mandatoryCategories(draft).length + ownVisit;
}

export function sameName(a: string, b: string): boolean {
  return a.trim().toLowerCase() === b.trim().toLowerCase();
}

export function sameDraft(a: SettingsDraft, b: SettingsDraft): boolean {
  const comparable = (draft: SettingsDraft) => JSON.stringify({ ...draft, visitKey: usesCategory(draft.mode) ? draft.visitKey : null });
  return comparable(a) === comparable(b);
}
