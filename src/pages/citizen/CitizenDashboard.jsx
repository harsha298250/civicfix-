import React, { useState, useEffect, useCallback, Suspense, lazy } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useApp } from '../../context/AppContext';
import { useTranslation } from '../../context/LanguageContext';
import { StatusBadge } from '../../components/common/StatusBadge';
import { PriorityBadge } from '../../components/common/PriorityBadge';
import { COMPLAINT_STATUS, CATEGORIES } from '../../constants/statusConstants';
import { TAMIL_NADU_DISTRICTS } from '../../constants/tamilNaduDistricts';
import { complaintService, hasValidCoordinates } from '../../services/complaintService';
import { ErrorBoundary } from '../../components/common/ErrorBoundary';
import { translateCategory } from '../../utils/i18nHelpers';

const TamilNaduOverviewMap = lazy(() =>
  import('../../components/common/TamilNaduOverviewMap').then((m) => ({ default: m.TamilNaduOverviewMap }))
);

export const CitizenDashboard = () => {
  const { currentUser, complaints, getCitizenComplaints, complaintsError, refreshComplaints, loading } = useApp();
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [activeFilter, setActiveFilter] = useState('ALL');
  const [searchTerm, setSearchTerm] = useState('');
  const [mapScope, setMapScope] = useState('MY'); // 'MY' (personal) | 'PUBLIC' (community)
  const [mapComplaints, setMapComplaints] = useState([]);
  const [mapLoading, setMapLoading] = useState(true);
  const [mapError, setMapError] = useState(null);
  const [mapCategory, setMapCategory] = useState('ALL');
  const [mapStatus, setMapStatus] = useState('ALL');
  const [mapDistrict, setMapDistrict] = useState('ALL');
  const [selectedMapComplaint, setSelectedMapComplaint] = useState(null);

  const loadPublicMapFeed = useCallback(() => {
    setMapLoading(true);
    setMapError(null);
    const params = {};
    if (mapStatus !== 'ALL') params.status = mapStatus;
    if (mapCategory !== 'ALL') params.category = mapCategory;
    complaintService.getPublicMapComplaints(params)
      .then((data) => {
        setMapComplaints(data);
        setSelectedMapComplaint((prev) => (prev ? data.find((c) => c.id === prev.id) || data[0] || null : data[0] || null));
      })
      .catch((err) => {
        setMapError(err.message || 'Failed to load civic issue map.');
      })
      .finally(() => {
        setMapLoading(false);
      });
  }, [mapStatus, mapCategory]);

  useEffect(() => {
    if (!loading && complaints.length === 0 && !complaintsError) {
      refreshComplaints();
    }
  }, []);

  useEffect(() => {
    loadPublicMapFeed();
  }, [loadPublicMapFeed]);

  // Strictly isolated to the authenticated citizen resident (declared before map source to avoid TDZ)
  const safeComplaints = Array.isArray(complaints) ? complaints : [];
  const myComplaints = getCitizenComplaints
    ? getCitizenComplaints(currentUser)
    : safeComplaints.filter(c => c && (c.citizen?.id === currentUser?.id || (currentUser?.email && c.citizen?.email?.toLowerCase() === currentUser?.email.toLowerCase())));

  const safeMapComplaints = Array.isArray(mapComplaints) ? mapComplaints : [];
  const activeMapSource = mapScope === 'MY' ? myComplaints : safeMapComplaints;
  const filteredMapComplaints = activeMapSource.filter((c) => {
    if (!c) return false;
    const matchesCategory = mapCategory === 'ALL' || c.category === mapCategory || c.categoryId === mapCategory;
    const matchesStatus = mapStatus === 'ALL' || c.status === mapStatus;
    const matchesDistrict =
      mapDistrict === 'ALL' ||
      (c.ward && String(c.ward).toLowerCase().includes(mapDistrict.toLowerCase())) ||
      (c.location?.address && String(c.location.address).toLowerCase().includes(mapDistrict.toLowerCase())) ||
      (c.location?.ward && String(c.location.ward).toLowerCase().includes(mapDistrict.toLowerCase()));
    return matchesCategory && matchesStatus && matchesDistrict;
  });

  const totalCount = myComplaints.length;
  const inProgressCount = myComplaints.filter(c => c.status === COMPLAINT_STATUS.IN_PROGRESS).length;
  const verificationCount = myComplaints.filter(c => c.status === COMPLAINT_STATUS.RESOLUTION_SUBMITTED).length;
  const resolvedCount = myComplaints.filter(c => c.status === COMPLAINT_STATUS.RESOLVED).length;

  const displayTotal = complaintsError ? '—' : loading ? '...' : totalCount;
  const displayInProgress = complaintsError ? '—' : loading ? '...' : inProgressCount;
  const displayVerification = complaintsError ? '—' : loading ? '...' : verificationCount;
  const displayResolved = complaintsError ? '—' : loading ? '...' : resolvedCount;

  const filteredComplaints = myComplaints.filter(c => {
    if (!c) return false;
    const matchesFilter =
      activeFilter === 'ALL' ? true :
      activeFilter === 'IN_PROGRESS' ? c.status === COMPLAINT_STATUS.IN_PROGRESS :
      activeFilter === 'RESOLUTION_SUBMITTED' ? c.status === COMPLAINT_STATUS.RESOLUTION_SUBMITTED :
      activeFilter === 'RESOLVED' ? c.status === COMPLAINT_STATUS.RESOLVED : true;

    const q = String(searchTerm || '').toLowerCase();
    const matchesSearch = !q ||
      String(c.title || '').toLowerCase().includes(q) ||
      String(c.id || '').toLowerCase().includes(q) ||
      String(c.location?.address || '').toLowerCase().includes(q);

    return matchesFilter && matchesSearch;
  });

  return (
    <div className="w-full flex flex-col gap-6">
      {/* Hero Banner matching Stitch Citizen Dashboard */}
      <section className="w-full bg-surface-container-lowest rounded-2xl shadow-sm border border-outline-variant/30 p-6 sm:p-8 relative overflow-hidden">
        <div className="absolute right-0 top-0 bottom-0 w-96 bg-gradient-to-l from-primary/10 via-secondary/5 to-transparent pointer-events-none" />
        <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-6 relative z-10">
          <div className="flex flex-col gap-1.5">
            <div className="flex items-center gap-2">
              <h1 className="font-headline-lg text-2xl sm:text-3xl font-extrabold text-on-surface">
                {t('citizenDashboard.welcome', { name: currentUser?.name ? currentUser.name.split(' ')[0] : 'Resident' })}
              </h1>
              <span className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full bg-surface-container-low text-primary-container text-xs font-semibold">
                <span className="w-1.5 h-1.5 rounded-full bg-primary-container" />
                {t('citizenDashboard.verifiedResident')}
              </span>
            </div>
            <p className="text-body-md text-sm text-on-surface-variant">
              {t('citizenDashboard.subtitle')}
            </p>
            <div className="flex flex-wrap items-center gap-3 pt-1 text-xs text-tertiary">
              <span className="flex items-center gap-1">
                <span className="material-symbols-outlined text-[14px]">update</span>
                <span>{t('citizenDashboard.realTimeSyncActive')}</span>
              </span>
              <span>•</span>
              <span className="flex items-center gap-1 text-on-surface font-medium">
                <span className="material-symbols-outlined text-[14px] text-primary-container">near_me</span>
                <span>{currentUser?.ward || t('profile.locationNotSet') || 'Location not set'}</span>
              </span>
              <span>•</span>
              <span className="flex items-center gap-1 text-secondary font-medium">
                <span className="material-symbols-outlined text-[14px]">rule</span>
                <span>{t('citizenDashboard.ruleTriageActive')}</span>
              </span>
            </div>
          </div>

          {/* Primary Action Callout */}
          <div className="flex items-center bg-surface-container-low p-4 rounded-xl gap-4 border border-outline-variant/30 shrink-0">
            <div className="flex flex-col text-left">
              <span className="font-title text-sm font-bold text-on-surface">{t('citizenDashboard.reportNewDefect')}</span>
              <span className="text-xs text-tertiary max-w-[200px]">
                {t('citizenDashboard.spottedPrompt')}
              </span>
            </div>
            <Link
              to="/citizen/complaints/new"
              className="px-4 py-2.5 rounded-xl bg-primary-container hover:bg-primary text-white font-semibold text-xs transition-all shadow-sm flex items-center gap-2 whitespace-nowrap active:scale-98"
            >
              <span className="material-symbols-outlined text-[18px]">add_circle</span>
              <span>{t('citizenDashboard.reportNewDefect')}</span>
            </Link>
          </div>
        </div>
      </section>

      {complaintsError && (
        <div className="p-4 bg-red-50 border border-red-200 rounded-2xl flex items-center justify-between text-red-800 text-xs">
          <div className="flex items-center gap-2">
            <span className="material-symbols-outlined text-red-600 text-[20px]">error</span>
            <span>{complaintsError}</span>
          </div>
          <button
            onClick={refreshComplaints}
            className="px-3 py-1.5 bg-red-600 hover:bg-red-700 text-white font-semibold rounded-lg shrink-0 transition-colors flex items-center gap-1"
          >
            <span className="material-symbols-outlined text-[16px]">refresh</span>
            <span>{t('citizenDashboard.retry')}</span>
          </button>
        </div>
      )}

      {/* 4 Summary Metric Cards matching Stitch */}
      <section className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <div className="bg-surface-container-lowest p-5 rounded-2xl shadow-sm border border-outline-variant/30 flex flex-col justify-between hover:shadow-md transition-shadow">
          <div className="flex items-center justify-between mb-2">
            <span className="text-xs font-semibold text-tertiary uppercase tracking-wider">{t('citizenDashboard.totalReports')}</span>
            <div className="w-8 h-8 rounded-lg bg-surface-container-low flex items-center justify-center text-primary-container">
              <span className="material-symbols-outlined text-[18px]">folder_shared</span>
            </div>
          </div>
          <div className="flex items-baseline gap-2">
            <span className="font-display text-3xl font-extrabold text-on-surface">{displayTotal}</span>
            <span className="text-xs text-primary font-semibold">{t('citizenDashboard.indexed100')}</span>
          </div>
          <span className="text-[11px] text-tertiary mt-2">{t('citizenDashboard.activeInLedger')}</span>
        </div>

        <div className="bg-surface-container-lowest p-5 rounded-2xl shadow-sm border border-outline-variant/30 flex flex-col justify-between hover:shadow-md transition-shadow">
          <div>
            <div className="flex items-center justify-between mb-2">
              <span className="text-xs font-semibold text-tertiary uppercase tracking-wider">{t('citizenDashboard.reportsWorkedOn')}</span>
              <div className="w-8 h-8 rounded-lg bg-primary/10 flex items-center justify-center text-primary">
                <span className="material-symbols-outlined text-[18px]">engineering</span>
              </div>
            </div>
            <div className="flex items-baseline gap-2">
              <span className="font-display text-3xl font-extrabold text-primary">{displayInProgress}</span>
              <span className="text-xs text-primary font-semibold">{t('citizenDashboard.crewsOnSite')}</span>
            </div>
            <p className="text-[11px] text-tertiary mt-2">
              {t('citizenDashboard.workedOnDesc')}
            </p>
          </div>
          <div className="pt-3 border-t border-outline-variant/20 mt-3">
            <Link
              to="/citizen/complaints?status=IN_PROGRESS"
              className="inline-flex items-center gap-1.5 text-xs font-semibold text-primary hover:text-primary-container transition-colors group"
            >
              <span>{t('citizenDashboard.trackWork')}</span>
              <span className="material-symbols-outlined text-[14px] transition-transform group-hover:translate-x-0.5">arrow_forward</span>
            </Link>
          </div>
        </div>

        <div className="bg-surface-container-lowest p-5 rounded-2xl shadow-sm border border-outline-variant/30 flex flex-col justify-between hover:shadow-md transition-shadow">
          <div>
            <div className="flex items-center justify-between mb-2">
              <span className="text-xs font-semibold text-tertiary uppercase tracking-wider">{t('citizenDashboard.awaitingVerification')}</span>
              <div className="w-8 h-8 rounded-lg bg-secondary/10 flex items-center justify-center text-secondary">
                <span className="material-symbols-outlined text-[18px]">fact_check</span>
              </div>
            </div>
            <div className="flex items-baseline gap-2">
              <span className="font-display text-3xl font-extrabold text-secondary">{displayVerification}</span>
              <span className="text-xs text-secondary font-semibold">{t('citizenDashboard.resolutionSubmitted')}</span>
            </div>
            <p className="text-[11px] text-tertiary mt-2">
              {t('citizenDashboard.awaitingVerificationDesc')}
            </p>
          </div>
          <div className="pt-3 border-t border-outline-variant/20 mt-3">
            <Link
              to="/citizen/complaints?status=RESOLUTION_SUBMITTED"
              className="inline-flex items-center gap-1.5 text-xs font-semibold text-secondary hover:text-secondary-container transition-colors group"
            >
              <span>{t('citizenDashboard.viewStatus')}</span>
              <span className="material-symbols-outlined text-[14px] transition-transform group-hover:translate-x-0.5">arrow_forward</span>
            </Link>
          </div>
        </div>

        <div className="bg-surface-container-lowest p-5 rounded-2xl shadow-sm border border-outline-variant/30 flex flex-col justify-between hover:shadow-md transition-shadow">
          <div className="flex items-center justify-between mb-2">
            <span className="text-xs font-semibold text-tertiary uppercase tracking-wider">{t('citizenDashboard.verifiedResolved')}</span>
            <div className="w-8 h-8 rounded-lg bg-emerald-500/10 flex items-center justify-center text-emerald-700">
              <span className="material-symbols-outlined text-[18px]">check_circle</span>
            </div>
          </div>
          <div className="flex items-baseline gap-2">
            <span className="font-display text-3xl font-extrabold text-emerald-700">{displayResolved}</span>
            <span className="text-xs text-emerald-600 font-semibold">{t('citizenDashboard.verified100')}</span>
          </div>
          <span className="text-[11px] text-tertiary mt-2">{t('citizenDashboard.closedCases')}</span>
        </div>
      </section>

      {/* Main Workspace Split Grid */}
      <section className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
        {/* Left Column: Complaint List (8 cols) */}
        <div className="lg:col-span-8 bg-surface-container-lowest rounded-2xl p-6 shadow-sm border border-outline-variant/30 space-y-5">
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
            <div>
              <h2 className="font-title text-base font-bold text-on-surface">{t('citizenDashboard.registeredComplaints')}</h2>
              <p className="text-xs text-on-surface-variant">{t('citizenDashboard.realTimeOps')}</p>
            </div>

            {/* Filter Tabs */}
            <div className="flex flex-wrap items-center gap-1 bg-surface-container-low p-1 rounded-xl text-xs">
              {[
                { id: 'ALL', label: t('citizenDashboard.allReports') },
                { id: 'IN_PROGRESS', label: t('citizenDashboard.tabInProgress') },
                { id: 'RESOLUTION_SUBMITTED', label: t('citizenDashboard.tabVerification') },
                { id: 'RESOLVED', label: t('citizenDashboard.tabResolved') }
              ].map(tab => (
                <button
                  key={tab.id}
                  onClick={() => setActiveFilter(tab.id)}
                  className={`px-3 py-1 rounded-lg font-semibold transition-all whitespace-nowrap ${
                    activeFilter === tab.id
                      ? 'bg-surface-container-lowest text-primary shadow-sm'
                      : 'text-tertiary hover:text-on-surface'
                  }`}
                >
                  {tab.label}
                </button>
              ))}
            </div>
          </div>

          {/* Search Box */}
          <div className="relative">
            <span className="material-symbols-outlined absolute left-3 top-2.5 text-tertiary text-[18px]">
              search
            </span>
            <input
              id="citizen-dashboard-search"
              type="text"
              aria-label={t('citizenDashboard.searchPlaceholder')}
              placeholder={t('citizenDashboard.searchPlaceholder')}
              value={searchTerm}
              onChange={(e) => setSearchTerm(e.target.value)}
              className="w-full pl-9 pr-4 py-2 bg-surface-container-low rounded-xl text-xs text-on-surface placeholder:text-outline border border-transparent focus:border-primary-container focus:bg-surface-container-lowest focus:outline-none transition-all"
            />
          </div>

          {/* Complaints Table/Cards */}
          <ErrorBoundary scoped title={t('citizenDashboard.registeredComplaints')} onReset={refreshComplaints}>
          <div className="space-y-3">
            {complaintsError ? (
              <div className="text-center py-12 bg-surface-container-low rounded-xl p-6 space-y-3 border border-red-200">
                <span className="material-symbols-outlined text-red-600 text-[36px]">cloud_off</span>
                <p className="font-semibold text-sm text-on-surface">{t('citizenDashboard.unableToLoad')}</p>
                <p className="text-xs text-on-surface-variant max-w-sm mx-auto">
                  {complaintsError}
                </p>
                <button
                  type="button"
                  onClick={refreshComplaints}
                  className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-primary-container text-white text-xs font-semibold shadow-sm hover:bg-primary transition-colors"
                >
                  <span className="material-symbols-outlined text-[16px]">refresh</span>
                  <span>{t('citizenDashboard.retry')}</span>
                </button>
              </div>
            ) : filteredComplaints.length === 0 ? (
              <div className="text-center py-12 bg-surface-container-low rounded-xl p-6 space-y-3">
                <span className="material-symbols-outlined text-tertiary text-[36px]">inbox</span>
                <p className="font-semibold text-sm text-on-surface">{t('citizenDashboard.noComplaintsMatch')}</p>
                <p className="text-xs text-tertiary max-w-sm mx-auto">
                  {t('citizenDashboard.noComplaintsAdjust')}
                </p>
                <Link
                  to="/citizen/complaints/new"
                  className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-primary-container text-white text-xs font-semibold shadow-sm hover:bg-primary"
                >
                  <span className="material-symbols-outlined text-[16px]">add_location_alt</span>
                  <span>{t('citizenDashboard.fileReportNow')}</span>
                </Link>
              </div>
            ) : (
              filteredComplaints.map(item => (
                <div
                  key={item.id || Math.random()}
                  className="p-4 rounded-xl border border-outline-variant/40 hover:border-primary-container/40 bg-surface-container-lowest hover:bg-surface-container-low/30 transition-all flex flex-col sm:flex-row sm:items-center justify-between gap-4 group"
                >
                  <div className="flex-1 min-w-0 space-y-1.5">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="font-code text-xs font-bold text-on-surface bg-surface-container px-2 py-0.5 rounded">
                        #{item.id || '—'}
                      </span>
                      <StatusBadge status={item.status} size="sm" />
                      <PriorityBadge priority={item.priority} />
                      <span className="text-[11px] text-tertiary flex items-center gap-1">
                        <span className="material-symbols-outlined text-[13px]">calendar_today</span>
                        <span>{item.createdAt ? new Date(item.createdAt).toLocaleDateString() : '—'}</span>
                      </span>
                    </div>

                    <h3 className="font-title text-sm font-bold text-on-surface group-hover:text-primary transition-colors truncate">
                      {item.title || t('citizenDashboard.untitledIssue', 'Civic Issue')}
                    </h3>

                    <div className="flex items-center gap-2 text-xs text-on-surface-variant truncate">
                      <span className="material-symbols-outlined text-[14px] text-tertiary shrink-0">location_on</span>
                      <span className="truncate">{item.location?.address}</span>
                      <span>•</span>
                      <span className="text-primary-container font-semibold truncate">{item.category}</span>
                    </div>

                    {item.progressPercent > 0 && (
                      <div className="pt-1 flex items-center gap-2">
                        <div className="w-24 bg-surface-container-high rounded-full h-1.5 overflow-hidden">
                          <div
                            className="bg-primary-container h-full rounded-full transition-all"
                            style={{ width: `${item.progressPercent}%` }}
                          />
                        </div>
                        <span className="text-[10px] text-tertiary font-code">{item.progressPercent}% {t('citizenDashboard.progress')}</span>
                        {item.assignedWorker && (
                          <span className="text-[10px] text-on-surface-variant font-medium">
                            · {t('citizenDashboard.assigned')} {item.assignedWorker.name}
                          </span>
                        )}
                      </div>
                    )}
                  </div>

                  <div className="flex items-center gap-2 sm:self-center shrink-0">
                    <Link
                      to={`/citizen/complaints/${item.id}`}
                      className="px-3.5 py-2 rounded-xl bg-surface-container hover:bg-primary-container hover:text-white text-on-surface font-semibold text-xs transition-all flex items-center gap-1 shadow-sm"
                    >
                      <span>{t('citizenDashboard.trackDetails')}</span>
                      <span className="material-symbols-outlined text-[16px]">chevron_right</span>
                    </Link>
                  </div>
                </div>
              ))
            )}
          </div>
          </ErrorBoundary>
        </div>

        {/* Right Column: Community & Triage Feed (4 cols) */}
        <div className="lg:col-span-4 space-y-6">
          {/* Municipal Resolution Standards & Privacy Notice Card */}
          <div className="bg-surface-container-lowest rounded-2xl p-5 shadow-sm border border-outline-variant/30 space-y-3">
            <div className="flex items-center justify-between">
              <span className="font-title text-xs font-bold text-on-surface uppercase tracking-wider flex items-center gap-1.5">
                <span className="material-symbols-outlined text-[16px] text-primary-container">verified_user</span>
                <span>{t('citizenDashboard.dataIsolationTitle')}</span>
              </span>
              <span className="text-[10px] font-code text-primary-container font-semibold">{t('citizenDashboard.dataIsolationStatus')}</span>
            </div>
            <p className="text-xs text-on-surface-variant leading-relaxed">
              {t('citizenDashboard.dataIsolationDesc')}
            </p>
            <div className="pt-2 border-t border-outline-variant/20 flex items-center justify-between text-xs">
              <span className="text-tertiary">{t('citizenDashboard.resolutionVerification')}</span>
              <span className="font-semibold text-primary">{t('citizenDashboard.officerInspected')}</span>
            </div>
          </div>

          {/* Rule-Based Triage Telemetry Card */}
          <div className="bg-surface-container-lowest rounded-2xl p-5 shadow-sm border border-outline-variant/30 space-y-3">
            <div className="flex items-center gap-2 text-secondary font-bold text-xs uppercase tracking-wider">
              <span className="material-symbols-outlined text-[18px]">rule</span>
              <span>{t('citizenDashboard.ruleTriageTitle')}</span>
            </div>
            <p className="text-xs text-on-surface-variant leading-relaxed">
              {t('citizenDashboard.ruleTriageDesc')}
            </p>
            <div className="bg-surface-container-low p-3 rounded-xl space-y-2 text-xs">
              <div className="flex justify-between">
                <span className="text-tertiary">{t('citizenDashboard.duplicateDetection')}</span>
                <span className="font-semibold text-on-surface">{t('citizenDashboard.clustered3')}</span>
              </div>
              <div className="flex justify-between">
                <span className="text-tertiary">{t('citizenDashboard.meanTriageLatency')}</span>
                <span className="font-semibold text-primary-container font-code">1.4s</span>
              </div>
              <div className="flex justify-between">
                <span className="text-tertiary">{t('citizenDashboard.inspectionPrecision')}</span>
                <span className="font-semibold text-emerald-600">98.4%</span>
              </div>
            </div>
          </div>
        </div>
      </section>

      {/* Citizen Civic Issue Map Section (Sanitized Public/Citizen Policy Feed) */}
      <ErrorBoundary scoped title={t('citizenMap.breadcrumbTitle', 'Civic Issue Map')} onReset={loadPublicMapFeed}>
      <section className="bg-surface-container-lowest rounded-2xl p-5 sm:p-6 shadow-sm border border-outline-variant/30 space-y-4">
        <div className="flex flex-col md:flex-row md:items-center justify-between gap-3">
          <div>
            <div className="inline-flex items-center gap-1.5 text-xs font-bold text-primary-container uppercase tracking-wider">
              <span className="material-symbols-outlined text-[16px]">map</span>
              <span>{t('citizenMap.breadcrumbTitle', 'Civic Issue Map')}</span>
            </div>
            <h2 className="font-title text-lg font-bold text-on-surface mt-0.5">
              {t('publicMap.title', 'Tamil Nadu Sanitized Civic Issue Map')}
            </h2>
            <p className="text-xs text-on-surface-variant">
              {t('publicMap.privacyNotice', 'Privacy-preserving community view: reporter identities and private evidence are never exposed.')}
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2 shrink-0">
            <div className="flex items-center p-1 rounded-xl bg-surface-container-low text-xs">
              <button
                type="button"
                onClick={() => setMapScope('MY')}
                className={`px-3 py-1.5 rounded-lg font-semibold transition-all ${
                  mapScope === 'MY' ? 'bg-surface-container-lowest text-primary shadow-sm' : 'text-tertiary'
                }`}
              >
                My Complaints ({myComplaints.length})
              </button>
              <button
                type="button"
                onClick={() => setMapScope('PUBLIC')}
                className={`px-3 py-1.5 rounded-lg font-semibold transition-all ${
                  mapScope === 'PUBLIC' ? 'bg-surface-container-lowest text-primary shadow-sm' : 'text-tertiary'
                }`}
              >
                Community Feed
              </button>
            </div>
            <Link
              to="/citizen/map"
              className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-surface-container-low hover:bg-surface-container text-primary font-semibold text-xs border border-outline-variant/40 shrink-0"
            >
              <span className="material-symbols-outlined text-[16px]">open_in_new</span>
              <span>{t('landing.liveCityMap', 'Open Full Map')}</span>
            </Link>
          </div>
        </div>

        {/* Map Filters */}
        <div className="flex flex-wrap items-center gap-3 text-xs pt-2 border-t border-outline-variant/30">
          <select
            aria-label="Filter civic map by category"
            value={mapCategory}
            onChange={(e) => setMapCategory(e.target.value)}
            className="px-3 py-2 rounded-xl bg-surface-container-low border border-outline-variant/40 text-xs text-on-surface font-semibold"
          >
            <option value="ALL">{t('publicMap.allCategories', 'All Categories')}</option>
            {CATEGORIES.map((cat) => (
              <option key={cat.id} value={cat.id}>{cat.name}</option>
            ))}
          </select>

          <select
            aria-label="Filter civic map by status"
            value={mapStatus}
            onChange={(e) => setMapStatus(e.target.value)}
            className="px-3 py-2 rounded-xl bg-surface-container-low border border-outline-variant/40 text-xs text-on-surface font-semibold"
          >
            <option value="ALL">{t('publicMap.allStatuses', 'All Statuses')}</option>
            <option value="SUBMITTED">{t('status.SUBMITTED')}</option>
            <option value="UNDER_REVIEW">{t('status.UNDER_REVIEW')}</option>
            <option value="ASSIGNED">{t('status.ASSIGNED')}</option>
            <option value="IN_PROGRESS">{t('status.IN_PROGRESS')}</option>
            <option value="RESOLVED">{t('status.RESOLVED')}</option>
          </select>

          <select
            aria-label="Filter civic map by district"
            value={mapDistrict}
            onChange={(e) => setMapDistrict(e.target.value)}
            className="px-3 py-2 rounded-xl bg-surface-container-low border border-outline-variant/40 text-xs text-on-surface font-semibold"
          >
            <option value="ALL">All Tamil Nadu Districts</option>
            {TAMIL_NADU_DISTRICTS.map((d) => (
              <option key={d.name} value={d.name}>{d.name}</option>
            ))}
          </select>
        </div>

        {mapError ? (
          <div className="p-6 bg-red-50 border border-red-200 rounded-xl flex flex-col sm:flex-row items-center justify-between gap-3 text-xs text-red-800">
            <div className="flex items-center gap-2">
              <span className="material-symbols-outlined text-red-600 text-[20px]">cloud_off</span>
              <span>{mapError}</span>
            </div>
            <button
              type="button"
              onClick={loadPublicMapFeed}
              className="px-3 py-1.5 bg-red-600 hover:bg-red-700 text-white font-semibold rounded-lg flex items-center gap-1"
            >
              <span className="material-symbols-outlined text-[15px]">refresh</span>
              <span>{t('common.retry', 'Retry')}</span>
            </button>
          </div>
        ) : (
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-4">
            <div className="lg:col-span-4 space-y-2 max-h-[480px] overflow-y-auto pr-1">
              {mapLoading ? (
                <div className="p-6 text-center text-xs text-tertiary">
                  <span className="material-symbols-outlined animate-spin text-2xl text-primary block mb-1">progress_activity</span>
                  <span>{t('common.loading', 'Loading map...')}</span>
                </div>
              ) : filteredMapComplaints.length === 0 ? (
                <div className="p-6 text-center text-xs text-tertiary bg-surface-container-low rounded-xl">
                  <span className="material-symbols-outlined text-3xl text-slate-400 block mb-1">location_off</span>
                  <span>No public issues match the selected filters.</span>
                </div>
              ) : (
                filteredMapComplaints.slice(0, 25).map((item) => {
                  const isSelected = selectedMapComplaint?.id === item.id;
                  const hasCoords = hasValidCoordinates(item.location?.coordinates);
                  return (
                    <button
                      type="button"
                      key={item.id}
                      onClick={() => setSelectedMapComplaint(item)}
                      className={`w-full text-left p-3 rounded-xl border transition-all ${
                        isSelected
                          ? 'border-primary-container bg-surface-container-low ring-1 ring-primary-container'
                          : 'border-outline-variant/40 bg-surface-container-lowest hover:bg-surface-container-low/40'
                      }`}
                    >
                      <div className="flex items-center justify-between text-[11px] mb-1">
                        <span className="font-mono font-bold text-on-surface">#{item.id}</span>
                        <PriorityBadge priority={item.priority} />
                      </div>
                      <p className="text-xs font-semibold text-on-surface truncate">
                        {item.title || translateCategory(item.category, t)}
                      </p>
                      <div className="flex items-center justify-between mt-1.5 text-[10px] text-tertiary">
                        <span className="truncate">{item.location?.address || item.ward || 'Tamil Nadu'}</span>
                        <StatusBadge status={item.status} size="sm" showIcon={false} />
                      </div>
                      {!hasCoords && (
                        <span className="inline-block mt-1 text-[10px] font-medium text-amber-700 bg-amber-50 px-1.5 py-0.5 rounded">
                          Map location unavailable
                        </span>
                      )}
                    </button>
                  );
                })
              )}
            </div>

            <div className="lg:col-span-8 min-h-[480px] rounded-2xl overflow-hidden border border-outline-variant/30">
              <Suspense fallback={<div className="h-[480px] flex items-center justify-center text-xs text-tertiary">Loading map...</div>}>
                <TamilNaduOverviewMap
                  complaints={filteredMapComplaints}
                  selectedComplaintId={selectedMapComplaint?.id}
                  onSelectComplaint={(c) => setSelectedMapComplaint(c)}
                  height="480px"
                  getDetailUrl={(c) => mapScope === 'MY' ? `/citizen/complaints/${c.id}` : '/map'}
                />
              </Suspense>
            </div>
          </div>
        )}
      </section>
      </ErrorBoundary>
    </div>
  );
};
