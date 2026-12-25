export const environment = {
  production: false,
  apiBaseUrl: '',
  // Visit statistics (VisitStatisticsService). Off while siteId is null; see server/deploy/matomo/README.md.
  visitStatistics: {
    url: 'https://stats.einab.ch',
    siteId: null as number | null,
    host: 'einab.ch'
  }
};
