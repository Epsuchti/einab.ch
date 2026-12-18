import { CommonModule } from '@angular/common';
import { Component, OnInit, inject, signal, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { ConfirmationService, MenuItem, MessageService } from 'primeng/api';
import { ButtonModule } from 'primeng/button';
import { CardModule } from 'primeng/card';
import { InputTextModule } from 'primeng/inputtext';
import { Menu, MenuModule } from 'primeng/menu';

import { StorePortalOverview, StorePortalService, StorePortalStore, StorePortalSummary } from '../../api';
import { resolveApiError } from '../../core/api-error';
import { BezirkContextService } from '../../core/bezirk-context.service';
import { confirmAction } from '../../core/confirm-action';
import { I18nService } from '../../core/i18n.service';
import { SkeletonComponent, SkeletonRegionDirective } from '../../core/skeleton';
import { ZurichDateTimePipe } from '../../core/zurich-date-time.pipe';
import { storePortalSyncErrorText } from '../store-portal-page/store-portal-sync-error';

/** Company portals of the stores the user is responsible for on Foodsharing: open them and hand out their links. */
@Component({
  selector: 'app-store-portals-page',
  standalone: true,
  imports: [CommonModule, FormsModule, ButtonModule, CardModule, InputTextModule, MenuModule, ZurichDateTimePipe, SkeletonComponent, SkeletonRegionDirective],
  templateUrl: './store-portals-page.component.html',
  styleUrl: './store-portals-page.component.scss'
})
export class StorePortalsPageComponent implements OnInit {
  readonly i18n = inject(I18nService);
  protected readonly bezirkContext = inject(BezirkContextService);
  private readonly api = inject(StorePortalService);
  private readonly messageService = inject(MessageService);
  private readonly confirmationService = inject(ConfirmationService);
  private readonly router = inject(Router);

  protected readonly overview = signal<StorePortalOverview | null>(null);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly email = signal('');
  protected readonly password = signal('');
  protected readonly showConnectForm = signal(false);
  protected readonly actionItems = signal<MenuItem[]>([]);
  private readonly actionsMenu = viewChild<Menu>('actionsMenu');

  ngOnInit(): void {
    this.reload();
  }

  reload(): void {
    this.api.getStorePortalOverview().subscribe({
      next: (overview) => {
        this.overview.set(overview);
        this.loading.set(false);
      },
      error: (error) => {
        this.loading.set(false);
        this.showError(error);
      }
    });
  }

  connect(): void {
    if (!this.email().trim() || !this.password()) {
      return;
    }
    this.busy.set(true);
    this.api.connectStorePortalFoodsharing({ storePortalConnectRequest: { email: this.email().trim(), password: this.password() } }).subscribe({
      next: (overview) => {
        this.busy.set(false);
        this.password.set('');
        this.showConnectForm.set(false);
        this.overview.set(overview);
        this.messageService.add({ severity: 'success', summary: this.i18n.t('storePortals.connected') });
      },
      error: (error) => {
        this.busy.set(false);
        this.showError(error);
      }
    });
  }

  create(store: StorePortalStore): void {
    this.busy.set(true);
    this.api.createStorePortal({ createStorePortalRequest: { storeId: store.storeId } }).subscribe({
      next: () => {
        this.busy.set(false);
        this.messageService.add({ severity: 'success', summary: this.i18n.t('storePortals.created') });
        this.reload();
      },
      error: (error) => {
        this.busy.set(false);
        this.showError(error);
      }
    });
  }

  link(portal: StorePortalSummary): string {
    return portal.token ? `${window.location.origin}/firmenportal/${portal.token}` : '';
  }

  async copy(portal: StorePortalSummary): Promise<void> {
    try {
      await navigator.clipboard.writeText(this.link(portal));
      this.messageService.add({ severity: 'success', summary: this.i18n.t('storePortals.linkCopied') });
    } catch {
      this.messageService.add({ severity: 'warn', summary: this.i18n.t('surveys.copyFailed') });
    }
  }

  openActions(event: Event, portal: StorePortalSummary): void {
    const items: MenuItem[] = [
      { label: this.i18n.t(portal.token ? 'storePortals.renewLink' : 'storePortals.createLink'), icon: 'pi pi-refresh', command: () => this.renew(portal) }
    ];
    if (portal.token) {
      items.push({ label: this.i18n.t('storePortals.revokeLink'), icon: 'pi pi-lock', command: () => this.revoke(portal) });
    }
    items.push({ separator: true }, { label: this.i18n.t('storePortals.deletePortal'), icon: 'pi pi-trash', styleClass: 'menu-item--danger', command: () => this.delete(portal) });
    this.actionItems.set(items);
    this.actionsMenu()?.toggle(event);
  }

  open(portal: StorePortalSummary, tab?: string): void {
    void this.router.navigate(this.bezirkContext.route('store-portals', portal.id), tab ? { queryParams: { tab } } : {});
  }

  private renew(portal: StorePortalSummary): void {
    const run = () => this.api.renewStorePortalToken({ portalId: portal.id }).subscribe({
      next: () => {
        this.messageService.add({ severity: 'success', summary: this.i18n.t('storePortals.linkRenewed') });
        this.reload();
      },
      error: (error) => this.showError(error)
    });
    if (!portal.token) {
      run();
      return;
    }
    confirmAction(this.confirmationService, this.i18n, {
      header: this.i18n.t('storePortals.renewLink'),
      acceptLabel: this.i18n.t('storePortals.renewLink'),
      message: this.i18n.t('storePortals.renewConfirm'),
      accept: run
    });
  }

  private revoke(portal: StorePortalSummary): void {
    confirmAction(this.confirmationService, this.i18n, {
      header: this.i18n.t('storePortals.revokeLink'),
      acceptLabel: this.i18n.t('storePortals.revokeLink'),
      destructive: true,
      message: this.i18n.t('storePortals.revokeConfirm'),
      accept: () => this.api.revokeStorePortalToken({ portalId: portal.id }).subscribe({
        next: () => {
          this.messageService.add({ severity: 'success', summary: this.i18n.t('storePortals.linkRevoked') });
          this.reload();
        },
        error: (error) => this.showError(error)
      })
    });
  }

  private delete(portal: StorePortalSummary): void {
    confirmAction(this.confirmationService, this.i18n, {
      header: this.i18n.t('storePortals.deletePortal'),
      acceptLabel: this.i18n.t('confirmDialog.delete.accept'),
      destructive: true,
      message: `«${portal.storeName}»\n\n${this.i18n.t('storePortals.deleteConfirm')}${portal.pendingChanges > 0
        ? `\n\n${this.i18n.t('storePortals.deletePendingWarning').replace('{0}', String(portal.pendingChanges))}`
        : ''}`,
      accept: () => this.api.deleteStorePortal({ portalId: portal.id }).subscribe({
        next: () => {
          this.messageService.add({ severity: 'success', summary: this.i18n.t('storePortals.deleted') });
          this.reload();
        },
        error: (error) => this.showError(error)
      })
    });
  }

  private showError(error: unknown): void {
    this.messageService.add({ severity: 'error', summary: this.i18n.t('common.error'), detail: resolveApiError(error, this.i18n) });
  }

  syncErrorText(error: string): string {
    return storePortalSyncErrorText(error, this.i18n, false);
  }
}
