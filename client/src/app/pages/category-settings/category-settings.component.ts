import { NgTemplateOutlet } from '@angular/common';
import { Component, ElementRef, OnDestroy, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { ButtonModule } from 'primeng/button';
import { InputTextModule } from 'primeng/inputtext';
import { MessageService } from 'primeng/api';
import { finalize } from 'rxjs';

import { AdminService, CategorySettings, FairteilerVisitMode } from '../../api';
import { resolveApiError } from '../../core/api-error';
import { BezirkContextService } from '../../core/bezirk-context.service';
import { I18nService } from '../../core/i18n.service';
import { SkeletonComponent, SkeletonRegionDirective } from '../../core/skeleton';
import {
  CategoryDraft,
  GroupDraft,
  MAX_REQUIRED_COUNT,
  SettingsDraft,
  activeCategories,
  isNewKey,
  mandatoryCategories,
  membersOf,
  newKey,
  reach,
  sameDraft,
  sameName,
  toDraft,
  toRequest,
  totalEinAbs,
  VOLUNTARY,
  isVoluntary,
  usesCategory,
  visitCategory
} from './category-settings.model';

/** The one form or question that is open on the page. */
type Panel = 'category' | 'deleteCategory' | 'group' | 'dissolveGroup' | 'pick' | 'addCategory' | 'addGroup' | 'addVisit';

interface NameForm {
  name: string;
  nameEn: string;
  nameGws: string;
  groupKey: string | null;
  /** Set once the admin tried to submit; an empty name only shows as an error from then on. */
  tried: boolean;
}

interface SummaryItem {
  lead: string;
  rest: string;
}

interface UnsavedDraft {
  revision: string;
  draft: SettingsDraft;
  sequence: number;
}

/** Unsaved changes per Bezirk slug, so switching the tab or the Bezirk and coming back does not lose them. */
const UNSAVED = new Map<string, UnsavedDraft>();

const EMPTY_FORM: NameForm = { name: '', nameEn: '', nameGws: '', groupKey: null, tried: false };

/**
 * Categories, groups and the Fairteiler visit of a Bezirk. Changes stay on the page until they are saved together, so
 * an admin can rearrange everything and see in the preview what newcomers will have to do.
 */
@Component({
  selector: 'app-category-settings',
  standalone: true,
  imports: [NgTemplateOutlet, ButtonModule, InputTextModule, SkeletonComponent, SkeletonRegionDirective],
  templateUrl: './category-settings.component.html',
  styleUrl: './category-settings.component.scss'
})
export class CategorySettingsComponent implements OnDestroy {
  readonly bezirkSlug = input.required<string>();

  readonly i18n = inject(I18nService);
  private readonly adminApi = inject(AdminService);
  private readonly bezirkContext = inject(BezirkContextService);
  private readonly messageService = inject(MessageService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  protected readonly maxRequiredCount = MAX_REQUIRED_COUNT;
  protected readonly loading = signal(true);
  protected readonly loadFailed = signal(false);
  protected readonly saving = signal(false);
  protected readonly justSaved = signal(false);
  /** Someone else saved in the meantime; only loading the page again helps. */
  protected readonly outdated = signal(false);
  protected readonly draft = signal<SettingsDraft | null>(null);
  private readonly saved = signal<SettingsDraft | null>(null);
  private revision = '';
  /** The Bezirk the draft belongs to; while another one loads it differs from {@link bezirkSlug}. */
  private draftSlug = '';
  private sequence = 0;

  protected readonly panel = signal<{ kind: Panel; key: string | null } | null>(null);
  protected readonly form = signal<NameForm>(EMPTY_FORM);
  /** Tells what a change of the visit option did to the categories. */
  protected readonly visitNotice = signal('');
  private panelOpener: HTMLElement | null = null;

  protected readonly visitModes = [
    { value: FairteilerVisitMode.None, key: 'none', mandatory: false },
    { value: FairteilerVisitMode.DuringEinab, key: 'during', mandatory: true },
    { value: FairteilerVisitMode.OwnCategory, key: 'category', mandatory: true },
    { value: FairteilerVisitMode.Either, key: 'either', mandatory: true }
  ];

  protected readonly dirty = computed(() => {
    const draft = this.draft();
    const saved = this.saved();
    return !!draft && !!saved && !sameDraft(draft, saved);
  });
  protected readonly visit = computed(() => this.read(visitCategory, null));
  protected readonly mandatory = computed(() => this.read(mandatoryCategories, []));
  protected readonly voluntary = computed(() => this.read(activeCategories, []).filter(isVoluntary));
  protected readonly voluntaryKey = VOLUNTARY;
  protected readonly deleted = computed(() => this.draft()?.categories.filter((category) => category.deleted) ?? []);
  protected readonly total = computed(() => this.read(totalEinAbs, 0));
  protected readonly visitUsesCategory = computed(() => this.read((draft) => usesCategory(draft.mode), false));
  protected readonly visitChoices = computed(() => this.read(activeCategories, []).filter((category) => !category.groupKey && !category.online));
  protected readonly hasGroupedCategories = computed(() => this.read(activeCategories, []).some((category) => category.groupKey && !isVoluntary(category)));

  protected readonly problems = computed(() => this.read((draft) => this.findProblems(draft), []));
  protected readonly canSave = computed(() => this.dirty() && !this.problems().length && !this.saving() && !this.outdated());
  protected readonly statusText = computed(() => {
    if (this.dirty()) {
      return this.text(this.problems().length ? 'statusBlocked' : 'statusDirty');
    }
    return this.text(this.justSaved() ? 'statusSaved' : 'statusClean');
  });

  protected readonly summary = computed(() => this.read((draft) => this.summarize(draft), []));
  protected readonly bookingRules = computed(() => this.read((draft) => this.describeBookingRules(draft), []));

  constructor() {
    effect(() => {
      this.bezirkSlug();
      untracked(() => this.load());
    });
  }

  ngOnDestroy(): void {
    this.keepUnsaved();
  }

  private keepUnsaved(): void {
    const draft = this.draft();
    if (draft && this.dirty()) {
      UNSAVED.set(this.draftSlug, { revision: this.revision, draft, sequence: this.sequence });
    } else {
      UNSAVED.delete(this.draftSlug);
    }
  }

  protected load(): void {
    const bezirkSlug = this.bezirkSlug();
    this.keepUnsaved();
    this.loading.set(true);
    this.loadFailed.set(false);
    this.adminApi.getAdminCategorySettings({ bezirkSlug }).pipe(finalize(() => this.loading.set(false))).subscribe({
      next: (settings) => {
        if (bezirkSlug !== this.bezirkSlug()) {
          return;
        }
        this.draftSlug = bezirkSlug;
        this.apply(settings);
        const unsaved = UNSAVED.get(bezirkSlug);
        // Changes based on older settings would undo what someone else saved since.
        if (unsaved?.revision === settings.revision) {
          this.sequence = unsaved.sequence;
          this.draft.set(unsaved.draft);
        }
        this.justSaved.set(false);
      },
      error: (error) => {
        this.loadFailed.set(true);
        this.toastError(error);
      }
    });
  }

  protected save(): void {
    const draft = this.draft();
    if (!draft || !this.canSave()) {
      return;
    }
    this.saving.set(true);
    this.adminApi.updateAdminCategorySettings({ bezirkSlug: this.bezirkSlug(), categorySettings: toRequest(draft, this.revision) })
      .pipe(finalize(() => this.saving.set(false)))
      .subscribe({
        next: (settings) => {
          this.apply(settings);
          this.justSaved.set(true);
          this.messageService.add({ severity: 'success', summary: this.i18n.t('common.saved') });
          // The filters and forms of the other pages use the categories of the Bezirk list.
          this.bezirkContext.reloadBezirke().subscribe({ error: (error) => this.toastError(error) });
        },
        error: (error) => {
          this.outdated.set(error?.status === 409);
          this.toastError(error);
        }
      });
  }

  protected discard(): void {
    this.draft.set(this.saved());
    this.panel.set(null);
    this.visitNotice.set('');
    this.justSaved.set(false);
  }

  // --- Panels ---

  protected isOpen(kind: Panel, key: string | null = null): boolean {
    const panel = this.panel();
    return panel?.kind === kind && panel.key === key;
  }

  protected open(kind: Panel, key: string | null = null, form: Partial<NameForm> = {}): void {
    if (!this.panel()) {
      this.panelOpener = document.activeElement as HTMLElement | null;
    }
    this.form.set({ ...EMPTY_FORM, ...form });
    this.panel.set({ kind, key });
    setTimeout(() => this.host.nativeElement.querySelector<HTMLElement>('[data-panel-focus]')?.focus());
  }

  protected close(): void {
    this.panel.set(null);
    const opener = this.panelOpener;
    this.panelOpener = null;
    setTimeout(() => {
      if (opener?.isConnected) {
        opener.focus();
      } else {
        this.host.nativeElement.querySelector<HTMLElement>('[data-focus-fallback]')?.focus({ preventScroll: true });
      }
    });
  }

  protected toggleCategoryPanel(category: CategoryDraft): void {
    if (this.isOpen('category', category.key) || this.isOpen('deleteCategory', category.key)) {
      this.close();
    } else {
      this.open('category', category.key, {
        name: category.name, nameEn: category.nameEn ?? '', nameGws: category.nameGws ?? '', groupKey: category.groupKey
      });
    }
  }

  protected openGroupPanel(group: GroupDraft): void {
    this.open('group', group.key, { name: group.name, nameEn: group.nameEn ?? '', nameGws: group.nameGws ?? '' });
  }

  protected setForm(patch: Partial<NameForm>): void {
    this.form.update((form) => ({ ...form, ...patch }));
  }

  /** What is wrong with the name in the open form; an untouched empty name is not an error yet. */
  protected nameError(kind: 'category' | 'group', selfKey: string | null = null): string {
    const form = this.form();
    return !form.name.trim() && !form.tried ? '' : this.findNameError(kind, selfKey);
  }

  private findNameError(kind: 'category' | 'group', selfKey: string | null): string {
    const draft = this.draft()!;
    const name = this.form().name;
    if (!name.trim()) {
      return this.text(kind === 'group' ? 'groupNameMissing' : 'nameMissing');
    }
    if (kind === 'group') {
      return draft.groups.some((group) => group.key !== selfKey && sameName(group.name, name)) ? this.text('groupNameTaken') : '';
    }
    const twin = draft.categories.find((category) => category.key !== selfKey && sameName(category.name, name));
    return twin ? this.text(twin.deleted ? 'nameDeleted' : 'nameTaken') : '';
  }

  /** Marks the form as submitted; true when the name can be used. */
  private accept(kind: 'category' | 'group', selfKey: string | null = null): boolean {
    this.setForm({ tried: true });
    return !this.findNameError(kind, selfKey);
  }

  private formNames(): { name: string; nameEn: string | null; nameGws: string | null } {
    const form = this.form();
    return { name: form.name.trim(), nameEn: form.nameEn.trim() || null, nameGws: form.nameGws.trim() || null };
  }

  /** Enter in a name field submits its form; the shared template gets the action as a function. */
  protected readonly addGroupFn = () => this.addGroup();
  protected readonly addCategoryFn = () => this.addCategory();
  protected readonly addVisitFn = () => this.addVisitCategory();
  protected readonly applyGroupFn = (group: GroupDraft) => () => this.applyGroup(group);
  protected readonly applyCategoryFn = (category: CategoryDraft) => () => this.applyCategory(category);

  // --- Categories ---

  protected applyCategory(category: CategoryDraft): void {
    if (!this.accept('category', category.key)) {
      return;
    }
    this.patchCategory(category.key, { ...this.formNames(), groupKey: this.form().groupKey });
    this.close();
  }

  protected patchCategory(key: string, patch: Partial<CategoryDraft>): void {
    this.change((draft) => ({
      ...draft,
      categories: draft.categories.map((category) => category.key === key ? { ...category, ...patch } : category)
    }));
  }

  protected addCategory(): void {
    if (!this.accept('category')) {
      return;
    }
    this.appendCategory(this.form().groupKey);
    this.close();
  }

  private appendCategory(groupKey: string | null): string {
    const key = newKey(++this.sequence);
    this.change((draft) => ({
      ...draft,
      categories: [...draft.categories, {
        ...this.formNames(), key, groupKey, sameTeacherAllowed: true, repeatable: false, online: false, deleted: false, inUse: false
      }]
    }));
    return key;
  }

  protected deleteCategory(category: CategoryDraft): void {
    if (category.inUse) {
      this.patchCategory(category.key, { deleted: true });
    } else {
      this.change((draft) => ({ ...draft, categories: draft.categories.filter((entry) => entry.key !== category.key) }));
    }
    this.close();
  }

  protected restoreCategory(category: CategoryDraft): void {
    this.patchCategory(category.key, { deleted: false });
  }

  protected isNew(category: CategoryDraft): boolean {
    return isNewKey(category.key);
  }

  protected isVisit(category: CategoryDraft): boolean {
    return this.visit()?.key === category.key;
  }

  /** What moving the category to the group chosen in the form means for newcomers. */
  protected moveNote(category: CategoryDraft): string {
    if (this.isVisit(category)) {
      return this.text('moveVisit');
    }
    const target = this.form().groupKey;
    if (target === category.groupKey) {
      return this.text(target === VOLUNTARY ? 'voluntaryHint' : target ? 'staysInGroup' : 'staysMandatory');
    }
    const draft = this.draft()!;
    const name = this.i18n.categoryLabel(category);
    const total = this.einAbs(totalEinAbs({
      ...draft, categories: draft.categories.map((entry) => entry.key === category.key ? { ...entry, groupKey: target } : entry)
    }));
    if (target === VOLUNTARY) {
      return this.text('becomesVoluntary', { name, total });
    }
    if (target) {
      return (category.groupKey ? '' : this.text('noLongerMandatory', { name }) + ' ')
        + this.text('movesToGroup', { group: this.groupName(target), total });
    }
    if (isVoluntary(category)) {
      return this.text('newMandatory', { total });
    }
    return this.text('becomesMandatory', {
      name,
      group: this.groupName(category.groupKey),
      rest: this.categoryCount(membersOf(draft, category.groupKey!).length - 1),
      total
    });
  }

  protected deleteNotes(category: CategoryDraft): string[] {
    const draft = this.draft()!;
    const notes = [this.text(category.inUse ? 'deleteInUse' : 'deleteUnused')];
    if (category.inUse && !category.groupKey) {
      notes.push(this.text('deletePlacesGone'));
    }
    if (this.isVisit(category)) {
      notes.push(this.text('deleteVisit'));
    } else if (isVoluntary(category)) {
      notes.push(this.text('deletePlacesStay'));
    } else if (category.groupKey) {
      if (category.inUse) {
        notes.push(this.text('deletePlacesStayGroup'));
      }
      const group = draft.groups.find((entry) => entry.key === category.groupKey)!;
      const rest = membersOf(draft, group.key).filter((entry) => entry.key !== category.key);
      notes.push(this.text('deleteFromGroup', { group: this.i18n.categoryLabel(group), rest: this.categoryCount(rest.length) })
        + (rest.length && group.requiredCount > reach(rest) ? ' ' + this.text('deleteUnreachable', { count: this.einAbs(group.requiredCount) }) : ''));
    } else {
      notes.push(this.text('deleteMandatory'));
    }
    return notes;
  }

  protected restoreNote(category: CategoryDraft): string {
    const draft = this.draft()!;
    if (isVoluntary(category)) {
      return this.text('restoreVoluntary');
    }
    if (category.groupKey) {
      return this.text('restoreToGroup', { group: this.groupName(category.groupKey) });
    }
    if (usesCategory(draft.mode) && draft.visitKey === category.key && !category.online) {
      return this.text('restoreAsVisit');
    }
    const restored = draft.categories.map((entry) => entry.key === category.key ? { ...entry, deleted: false } : entry);
    return this.text('restoreMandatory', { total: this.einAbs(totalEinAbs({ ...draft, categories: restored })) });
  }

  protected newCategoryNote(): string {
    const target = this.form().groupKey;
    if (target === VOLUNTARY) {
      return this.text('voluntaryHint');
    }
    return target
      ? this.text('newInGroup', { group: this.groupName(target) })
      : this.text('newMandatory', { total: this.einAbs(this.total() + 1) });
  }

  // --- Groups ---

  protected members(group: GroupDraft): CategoryDraft[] {
    return membersOf(this.draft()!, group.key);
  }

  /** The highest number the group's categories allow, or null when the number is fine. */
  protected reachableCount(group: GroupDraft): number | null {
    const members = this.members(group);
    return members.length && group.requiredCount > reach(members) ? reach(members) : null;
  }

  protected setRequiredCount(group: GroupDraft, requiredCount: number): void {
    this.patchGroup(group.key, { requiredCount: Math.min(MAX_REQUIRED_COUNT, Math.max(1, requiredCount)) });
  }

  private patchGroup(key: string, patch: Partial<GroupDraft>): void {
    this.change((draft) => ({ ...draft, groups: draft.groups.map((group) => group.key === key ? { ...group, ...patch } : group) }));
  }

  protected applyGroup(group: GroupDraft): void {
    if (this.accept('group', group.key)) {
      this.patchGroup(group.key, this.formNames());
      this.close();
    }
  }

  protected addGroup(): void {
    if (!this.accept('group')) {
      return;
    }
    const key = newKey(++this.sequence);
    this.change((draft) => ({ ...draft, groups: [...draft.groups, { ...this.formNames(), key, requiredCount: 1 }] }));
    this.open('pick', key);
  }

  protected dissolveGroup(group: GroupDraft): void {
    this.change((draft) => ({
      ...draft,
      groups: draft.groups.filter((entry) => entry.key !== group.key),
      // Deleted categories leave the group too: restored, they are mandatory for everyone.
      categories: draft.categories.map((category) => category.groupKey === group.key ? { ...category, groupKey: null } : category)
    }));
    this.close();
  }

  protected dissolveNote(group: GroupDraft): string {
    const count = this.members(group).length;
    if (!count) {
      return this.text('dissolveEmpty');
    }
    return this.plural('dissolve', count, { total: this.einAbs(this.total() - group.requiredCount + count) });
  }

  /** Categories that can be moved into the group. */
  protected pickable(group: GroupDraft): CategoryDraft[] {
    return activeCategories(this.draft()!).filter((category) => category.groupKey !== group.key && !this.isVisit(category));
  }

  protected origin(category: CategoryDraft): string {
    if (isVoluntary(category)) {
      return this.text('voluntary');
    }
    return category.groupKey ? this.text('fromGroup', { group: this.groupName(category.groupKey) }) : this.text('mandatory');
  }

  protected groupName(key: string | null): string {
    return this.i18n.categoryLabel(this.draft()?.groups.find((group) => group.key === key));
  }

  // --- Fairteiler visit ---

  protected chooseMode(mode: FairteilerVisitMode): void {
    if (this.draft()?.mode !== mode) {
      this.changeVisit({ mode });
    }
  }

  protected chooseVisitCategory(category: CategoryDraft): void {
    if (!this.isVisit(category)) {
      this.changeVisit({ visitKey: category.key });
    }
  }

  protected addVisitCategory(): void {
    if (!this.accept('category')) {
      return;
    }
    const before = this.visit();
    const key = this.appendCategory(null);
    this.change((draft) => ({ ...draft, visitKey: key }));
    this.describeVisitChange(before);
    this.close();
  }

  private changeVisit(patch: Partial<Pick<SettingsDraft, 'mode' | 'visitKey'>>): void {
    const before = this.visit();
    this.change((draft) => ({ ...draft, ...patch }));
    this.describeVisitChange(before);
  }

  private describeVisitChange(before: CategoryDraft | null): void {
    const after = this.visit();
    if (before?.key === after?.key) {
      return;
    }
    const notes: string[] = [];
    if (before) {
      notes.push(this.text('visitWasMandatoryAgain', { name: this.i18n.categoryLabel(before) }));
    }
    if (after) {
      notes.push(this.text('visitIsNow', { name: this.i18n.categoryLabel(after) }));
    }
    const total = this.total();
    notes.push(after && this.draft()?.mode === FairteilerVisitMode.Either
      ? this.text('visitTotalEither', { total: this.einAbs(total), more: String(total + 1) })
      : this.text('visitTotal', { total: this.einAbs(total) }));
    this.visitNotice.set(notes.join(' '));
  }

  protected visitInfo(visit: CategoryDraft): string {
    return this.text(this.draft()?.mode === FairteilerVisitMode.OwnCategory ? 'visitInfoCategory' : 'visitInfoEither', { name: this.i18n.categoryLabel(visit) });
  }

  // --- Preview and checks ---

  private findProblems(draft: SettingsDraft): string[] {
    const problems: string[] = [];
    for (const group of draft.groups) {
      const members = membersOf(draft, group.key);
      const name = this.i18n.categoryLabel(group);
      if (!members.length) {
        problems.push(this.text('problemEmpty', { group: name }));
      } else if (group.requiredCount > reach(members)) {
        problems.push(this.text('problemUnreachable', { group: name, count: this.einAbs(group.requiredCount), categories: this.categoryCount(members.length) }));
      }
    }
    const active = activeCategories(draft).filter((category) => !isVoluntary(category));
    if (draft.mode === FairteilerVisitMode.DuringEinab && active.length && active.every((category) => category.online)) {
      problems.push(this.text('problemAllOnline'));
    }
    if (usesCategory(draft.mode) && !visitCategory(draft)) {
      problems.push(this.text('problemNoVisitCategory'));
    }
    return problems;
  }

  private summarize(draft: SettingsDraft): SummaryItem[] {
    const items: SummaryItem[] = draft.groups
      .map((group) => ({ group, members: membersOf(draft, group.key) }))
      .filter(({ members }) => members.length)
      .map(({ group, members }) => ({
        lead: this.einAbs(group.requiredCount),
        rest: this.text('summaryGroup', { group: this.i18n.categoryLabel(group), categories: this.names(members, 'disjunction') })
      }));
    const mandatory = mandatoryCategories(draft);
    if (mandatory.length) {
      items.push({ lead: this.text('summaryMandatory'), rest: this.names(mandatory) });
    }
    const visit = visitCategory(draft);
    const name = this.i18n.categoryLabel(visit);
    if (draft.mode === FairteilerVisitMode.DuringEinab) {
      items.push({ lead: this.text('summaryVisit'), rest: this.text('summaryVisitDuring') });
    } else if (visit) {
      items.push(draft.mode === FairteilerVisitMode.OwnCategory
        ? { lead: this.text('summaryVisitOwn'), rest: this.text('summaryVisitCategory', { name }) }
        : { lead: this.text('summaryVisit'), rest: this.text('summaryVisitEither', { name }) });
    }
    return items;
  }

  private describeBookingRules(draft: SettingsDraft): string[] {
    const offered = activeCategories(draft);
    const voluntary = offered.filter(isVoluntary);
    const voluntaryRules = voluntary.length ? [this.text('ruleVoluntary', { categories: this.names(voluntary) })] : [];
    const active = offered.filter((category) => !isVoluntary(category));
    if (!active.length) {
      return voluntaryRules;
    }
    const same = active.filter((category) => category.sameTeacherAllowed);
    const rules = [same.length === active.length
      ? this.text('ruleTeacherAll')
      : same.length ? this.text('ruleTeacherSome', { categories: this.names(same) }) : this.text('ruleTeacherNone')];
    const grouped = active.filter((category) => category.groupKey);
    if (grouped.length) {
      const repeatable = grouped.filter((category) => category.repeatable);
      rules.push(repeatable.length ? this.plural('ruleRepeatable', repeatable.length, { categories: this.names(repeatable) }) : this.text('ruleOnce'));
    }
    const online = offered.filter((category) => category.online);
    if (online.length) {
      rules.push(this.text('ruleOnline', { categories: this.names(online) }));
    }
    return [...rules, ...voluntaryRules];
  }

  // --- Texts ---

  protected text(key: string, values: Record<string, string> = {}): string {
    return Object.entries(values).reduce((text, [name, value]) => text.split(`{${name}}`).join(value), this.i18n.t('categorySettings.' + key));
  }

  private plural(key: string, count: number, values: Record<string, string> = {}): string {
    return this.text(key + (count === 1 ? 'One' : 'Many'), { count: String(count), ...values });
  }

  protected einAbs(count: number): string {
    return this.plural('einAbs', count);
  }

  protected categoryCount(count: number): string {
    return this.plural('categories', count);
  }

  private names(categories: CategoryDraft[], type: 'conjunction' | 'disjunction' = 'conjunction'): string {
    return new Intl.ListFormat(this.i18n.language() === 'en' ? 'en-GB' : 'de-CH', { type })
      .format(categories.map((category) => this.i18n.categoryLabel(category)));
  }

  // --- State ---

  private read<T>(select: (draft: SettingsDraft) => T, fallback: T): T {
    const draft = this.draft();
    return draft ? select(draft) : fallback;
  }

  private change(update: (draft: SettingsDraft) => SettingsDraft): void {
    this.draft.update((draft) => draft && update(draft));
    this.visitNotice.set('');
    this.justSaved.set(false);
  }

  private apply(settings: CategorySettings): void {
    const draft = toDraft(settings);
    this.revision = settings.revision;
    this.saved.set(draft);
    this.draft.set(draft);
    this.outdated.set(false);
    this.panel.set(null);
    this.visitNotice.set('');
  }

  private toastError(error: unknown): void {
    this.messageService.add({ severity: 'error', summary: this.i18n.t('common.error'), detail: resolveApiError(error, this.i18n), life: 10000 });
  }
}
