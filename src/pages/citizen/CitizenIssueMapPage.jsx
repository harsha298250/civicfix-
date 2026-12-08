import React, { useState, useEffect, useCallback } from 'react';
import { Link } from 'react-router-dom';
import { useApp } from '../../context/AppContext';
import { useTranslation } from '../../context/LanguageContext';
import { translateCategory, translateErrorMessage } from '../../utils/i18nHelpers';
import { complaintService, hasValidCoordinates } from '../../services/complaintService';
import { StatusBadge } from '../../components/common/StatusBadge';
import { PriorityBadge } from '../../components/common/PriorityBadge';
import { Breadcrumb } from '../../components/common/Breadcrumb';
import { TamilNaduOverviewMap } from '../../components/common/TamilNaduOverviewMap';
import CivicNavigationPanel from '../../components/common/CivicNavigationPanel';
import { CATEGORIES } from '../../constants/statusConstants';
import { TAMIL_NADU_DISTRICTS } from '../../constants/tamilNaduDistricts';

export const CitizenIssueMapPage = () => {
  const { currentUser, getCitizenComplaints, complaints: appComplaints, refreshComplaints } = useApp() || {};
  const { t } = useTranslation();
  const [mapScope, setMapScope] = useState('PUBLIC');
  const [complaints, setComplaints] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [selectedComplaint, setSelectedComplaint] = useState(null);
  const [viewMode, setViewMode] = useState('split'); // 'split' (desktop), 'list' / 'map'
  const [mobileView, setMobileView] = useState('list'); // 'list' | 'map' on < lg
  const [activeCategory, setActiveCategory] = useState('ALL');
  const [activeStatus, setActiveStatus] = useState('ALL');
  const [activeDistrict, setActiveDistrict] = useState('ALL');
  const [searchQuery, setSearchQuery] = useState('');
  const [showRoutePlanner, setShowRoutePlanner] = useState(false);
  const [activeRouteGeometry, setActiveRouteGeometry] = useState(null);

  const fetchComplaints = useCallback(() => {
    setLoading(true);
    setError(null);
    const params = {};
    if (activeStatus !== 'ALL') params.status = activeStatus;
    if (activeCategory !== 'ALL') params.category = activeCategory;

    if (mapScope === 'MY') {
      const fetchPromise = typeof refreshComplaints === 'function'
        ? refreshComplaints()
        : complaintService.getByCitizen(currentUser?.id, currentUser?.email, params);

      Promise.resolve(fetchPromise)
        .then((data) => {
          const list = Array.isArray(data) ? data : [];
          setComplaints(list);
          setSelectedComplaint((prev) => (prev ? list.find(c => c.id === prev.id) || list[0] || null : list[0] || null));
        })
        .catch((err) => {
          setError(err?.message || 'Failed to load your complaints map.');
        })
        .finally(() => {
          setLoading(false);
        });
      return;
    }

    complaintService.getPublicMapComplaints(params)
      .then((data) => {
        const list = Array.isArray(data) ? data : [];
        setComplaints(list);
        if (list.length > 0) {
          setSelectedComplaint((prev) => prev ? (list.find(c => c.id === prev.id) || list[0]) : list[0]);
        } else {
          setSelectedComplaint(null);
        }
      })
      .catch((err) => {
        setError(err.message || 'Failed to load community map feed.');
      })
      .finally(() => {
        setLoading(false);
      });
  }, [activeStatus, activeCategory, mapScope, currentUser?.id, currentUser?.email]);

  useEffect(() => {
    fetchComplaints();
  }, [fetchComplaints]);

  const myPersonalComplaints = typeof getCitizenComplaints === 'function'
    ? getCitizenComplaints(currentUser)
    : (Array.isArray(appComplaints) ? appComplaints : []);
  const activeSource = mapScope === 'MY'
    ? (myPersonalComplaints.length > 0 ? myPersonalComplaints : complaints)
    : complaints;

  // Filter complaints based on search and public criteria
  const filtered = activeSource.filter((c) => {
    if (!c) return false;
    const q = searchQuery.toLowerCase();
    const matchesSearch = !q ||
      (c.title && c.title.toLowerCase().includes(q)) ||
      (c.category && c.category.toLowerCase().includes(q)) ||
      (c.ward && c.ward.toLowerCase().includes(q)) ||
      (c.location?.address && c.location.address.toLowerCase().includes(q)) ||
      (c.id && String(c.id).toLowerCase().includes(q));

    const matchesCategory = activeCategory === 'ALL' || c.category === activeCategory || c.categoryId === activeCategory;
    const matchesStatus = activeStatus === 'ALL' || c.status === activeStatus;
    const matchesDistrict = activeDistrict === 'ALL' ||
      (c.ward && c.ward.toLowerCase().includes(activeDistrict.toLowerCase())) ||
      (c.location?.address && c.location.address.toLowerCase().includes(activeDistrict.toLowerCase())) ||
      (c.location?.ward && c.location.ward.toLowerCase().includes(activeDistrict.toLowerCase()));

    return matchesSearch && matchesCategory && matchesStatus && matchesDistrict;
  });

  // Filter valid geographic coordinates
  const validCoordinatesCount = filtered.filter(
    (c) => hasValidCoordinates(c.location?.coordinates)
  ).length;

  return (
    <div className="w-full flex flex-col gap-4">
      <Breadcrumb
        items={[
          { label: t('citizenMap.breadcrumbPortal'), path: '/citizen/dashboard', icon: 'home' },
          { label: t('citizenMap.breadcrumbTitle') }
        ]}
      />

      {/* Top Header & Public Controls */}
      {error && (
        <div className="p-4 bg-red-50 border border-red-200 rounded-2xl flex items-center justify-between text-red-800 text-xs">
          <div className="flex items-center gap-2">
            <span className="material-symbols-outlined text-red-600 text-[20px]">error</span>
            <span>{translateErrorMessage(error, t, 'citizenMap.unableToLoadMap')}</span>
          </div>
          <button
            onClick={fetchComplaints}
            className="px-3 py-1.5 bg-red-600 hover:bg-red-700 text-white font-semibold rounded-lg shrink-0 transition-colors flex items-center gap-1"
          >
            <span className="material-symbols-outlined text-[16px]">refresh</span>
            <span>{t('common.retry')}</span>
          </button>
        </div>
      )}
      <div className="bg-surface-container-lowest rounded-2xl p-4 sm:p-5 shadow-sm border border-outline-variant/30 space-y-4">
        <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-3">
          <div>
            <div className="flex items-center gap-2">
              <h1 className="font-headline-sm text-xl font-bold text-on-surface">{t('citizenMap.title')}</h1>
              <span className="font-code text-xs px-2.5 py-0.5 rounded-full bg-primary/10 text-primary font-bold">
                {t('citizenMap.gridBadge')}
              </span>
            </div>
            <p className="text-xs text-on-surface-variant mt-0.5">
              {t('citizenMap.subtitle')}
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            {/* Scope Switcher: Shared Community Map (Default) vs Personal My Complaints */}
            <div className="flex items-center p-1 rounded-xl bg-surface-container-low text-xs">
              <button
                type="button"
                onClick={() => setMapScope('PUBLIC')}
                className={`px-3 py-1.5 rounded-lg font-semibold transition-all ${
                  mapScope === 'PUBLIC' ? 'bg-surface-container-lowest text-primary shadow-sm' : 'text-tertiary'
                }`}
              >
                Community Map
              </button>
              <button
                type="button"
                onClick={() => setMapScope('MY')}
                className={`px-3 py-1.5 rounded-lg font-semibold transition-all ${
                  mapScope === 'MY' ? 'bg-surface-container-lowest text-primary shadow-sm' : 'text-tertiary'
                }`}
              >
                My Complaints ({myPersonalComplaints.length})
              </button>
            </div>

            {/* View Mode Switcher */}
            <div className="flex items-center p-1 rounded-xl bg-surface-container-low text-xs">
              <button
                type="button"
                onClick={() => setViewMode('split')}
                className={`px-3 py-1.5 rounded-lg font-semibold transition-all flex items-center gap-1.5 ${
                  viewMode === 'split' ? 'bg-surface-container-lowest text-primary shadow-sm' : 'text-tertiary'
                }`}
              >
                <span className="material-symbols-outlined text-[16px]">splitscreen</span>
                <span>{t('citizenMap.listAndMap')}</span>
              </button>
              <button
                type="button"
                onClick={() => setViewMode('map')}
                className={`px-3 py-1.5 rounded-lg font-semibold transition-all flex items-center gap-1.5 ${
                  viewMode === 'map' ? 'bg-surface-container-lowest text-primary shadow-sm' : 'text-tertiary'
                }`}
              >
                <span className="material-symbols-outlined text-[16px]">map</span>
                <span>{t('citizenMap.fullMap')}</span>
              </button>
            </div>

            <button
              type="button"
              onClick={() => setShowRoutePlanner((prev) => !prev)}
              aria-expanded={showRoutePlanner}
              className={`inline-flex items-center gap-1.5 px-3 py-2 rounded-xl text-xs font-semibold border transition-all ${
                showRoutePlanner
                  ? 'bg-teal-50 border-teal-300 text-teal-800'
                  : 'bg-surface-container-low border-outline-variant/40 text-on-surface hover:bg-surface-container'
              }`}
            >
              <span className="material-symbols-outlined text-[16px]">directions</span>
              <span>{t('publicMap.routePlannerTitle', 'Civic Route Planner')}</span>
            </button>

            <Link
              to="/citizen/complaints/new"
              className="px-4 py-2 bg-primary-container hover:bg-primary text-white text-xs font-semibold rounded-xl shadow-sm transition-all flex items-center gap-1.5"
            >
              <span className="material-symbols-outlined text-[16px]">add_location_alt</span>
              <span>{t('citizenMap.reportIssue')}</span>
            </Link>
          </div>
        </div>

        {/* Filter Bar */}
        <div className="flex flex-wrap items-center gap-3 pt-2 border-t border-outline-variant/30 text-xs">
          <div className="relative flex-1 min-w-[200px] max-w-xs">
            <span className="material-symbols-outlined absolute left-3 top-2 text-tertiary text-[18px]">
              search
            </span>
            <input
              type="text"
              placeholder={t('citizenMap.searchPlaceholder')}
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              className="w-full pl-9 pr-3 py-1.5 bg-surface-container-low rounded-xl text-xs text-on-surface placeholder:text-outline border border-transparent focus:border-primary-container focus:outline-none"
            />
          </div>

          <div className="flex items-center gap-2">
            <label className="text-tertiary text-[11px] font-semibold uppercase">{t('citizenMap.categoryLabel')}</label>
            <select
              value={activeCategory}
              onChange={(e) => setActiveCategory(e.target.value)}
              className="px-2.5 py-1.5 rounded-lg bg-surface-container-low border border-outline-variant/40 text-xs text-on-surface"
            >
              <option value="ALL">{t('citizenMap.allCategories')}</option>
              {CATEGORIES.map((cat) => (
                <option key={cat.id} value={cat.id}>
                  {translateCategory(cat.name, t)}
                </option>
              ))}
            </select>
          </div>

          <div className="flex items-center gap-2">
            <label className="text-tertiary text-[11px] font-semibold uppercase">{t('citizenMap.statusLabel')}</label>
            <select
              value={activeStatus}
              onChange={(e) => setActiveStatus(e.target.value)}
              className="px-2.5 py-1.5 rounded-lg bg-surface-container-low border border-outline-variant/40 text-xs text-on-surface"
            >
              <option value="ALL">{t('citizenMap.allStatuses')}</option>
              <option value="SUBMITTED">{t('status.SUBMITTED')}</option>
              <option value="UNDER_REVIEW">{t('status.UNDER_REVIEW')}</option>
              <option value="ASSIGNED">{t('status.ASSIGNED')}</option>
              <option value="IN_PROGRESS">{t('status.IN_PROGRESS')}</option>
              <option value="RESOLUTION_SUBMITTED">{t('status.RESOLUTION_SUBMITTED')}</option>
              <option value="RESOLVED">{t('status.RESOLVED')}</option>
            </select>
          </div>

          <div className="flex items-center gap-2">
            <label className="text-tertiary text-[11px] font-semibold uppercase">{t('citizenMap.districtLabel')}</label>
            <select
              value={activeDistrict}
              onChange={(e) => setActiveDistrict(e.target.value)}
              className="px-2.5 py-1.5 rounded-lg bg-surface-container-low border border-outline-variant/40 text-xs text-on-surface"
            >
              <option value="ALL">{t('citizenMap.allDistricts')}</option>
              {TAMIL_NADU_DISTRICTS.map((d) => (
                <option key={d.name} value={d.name}>
                  {d.name} ({d.region})
                </option>
              ))}
            </select>
          </div>

          <span className="text-tertiary text-xs ml-auto font-mono">
            {t('citizenMap.pinpointsMapped', { mapped: validCoordinatesCount, total: filtered.length })}
          </span>
        </div>
      </div>

      {showRoutePlanner && (
        <CivicNavigationPanel
          complaints={filtered}
          onRouteChange={setActiveRouteGeometry}
          onSelectComplaint={(c) => setSelectedComplaint(c)}
        />
      )}

      {/* Mobile List / Map Switcher (< lg) */}
      <div className="flex lg:hidden items-center p-1 rounded-xl bg-surface-container-low border border-outline-variant/30 text-xs">
        <button
          type="button"
          onClick={() => setMobileView('list')}
          className={`flex-1 py-2 px-3 rounded-lg font-semibold flex items-center justify-center gap-1.5 transition-all ${
            mobileView === 'list' ? 'bg-surface-container-lowest text-primary shadow-sm' : 'text-tertiary'
          }`}
        >
          <span className="material-symbols-outlined text-[16px]">format_list_bulleted</span>
          <span>Issues List ({filtered.length})</span>
        </button>
        <button
          type="button"
          onClick={() => setMobileView('map')}
          className={`flex-1 py-2 px-3 rounded-lg font-semibold flex items-center justify-center gap-1.5 transition-all ${
            mobileView === 'map' ? 'bg-surface-container-lowest text-primary shadow-sm' : 'text-tertiary'
          }`}
        >
          <span className="material-symbols-outlined text-[16px]">map</span>
          <span>Map View ({validCoordinatesCount})</span>
        </button>
      </div>

      {/* Main Map + Inspection Layout */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-4 lg:h-[650px]">
        {/* Split List (if not in map-only mode) (4 cols) */}
        {viewMode !== 'map' && (
          <div className={`${mobileView === 'map' ? 'hidden lg:flex' : 'flex'} lg:col-span-4 bg-surface-container-lowest rounded-2xl p-4 shadow-sm border border-outline-variant/30 flex-col lg:h-full lg:overflow-hidden`}>
            <div className="flex items-center justify-between pb-2 border-b border-outline-variant/30">
              <span className="text-xs font-bold text-tertiary uppercase tracking-wider">
                {t('citizenMap.publicIssuesList', { count: filtered.length })}
              </span>
              <span className="text-[10px] text-primary font-mono">{t('citizenMap.liveSync')}</span>
            </div>

            <div className="flex-1 overflow-y-auto space-y-2.5 pr-1 mt-3">
              {loading ? (
                <div className="p-8 text-center text-xs text-tertiary space-y-2">
                  <span className="material-symbols-outlined text-2xl animate-spin text-primary">progress_activity</span>
                  <p>{t('citizenMap.loadingReports')}</p>
                </div>
              ) : error ? (
                <div className="p-8 text-center text-xs space-y-3">
                  <span className="material-symbols-outlined text-3xl text-red-600">cloud_off</span>
                  <p className="font-semibold text-on-surface">{t('citizenMap.unableToLoadMap')}</p>
                  <p className="text-on-surface-variant">{translateErrorMessage(error, t, 'citizenMap.unableToLoadMap')}</p>
                  <button
                    onClick={fetchComplaints}
                    className="px-3 py-1.5 bg-primary-container text-white rounded-lg font-semibold hover:bg-primary transition-colors inline-flex items-center gap-1"
                  >
                    <span className="material-symbols-outlined text-[14px]">refresh</span>
                    <span>{t('common.retry')}</span>
                  </button>
                </div>
              ) : filtered.length > 0 ? (
                filtered.map((c) => {
                  const isSelected = selectedComplaint?.id === c.id;
                  const hasCoordinates = !c.locationSuppressed && hasValidCoordinates(c.location?.coordinates);
                  const dateStr = c.createdAt ? new Date(c.createdAt).toLocaleDateString() : null;

                  return (
                    <div
                      key={c.id}
                      role="button"
                      tabIndex={0}
                      onClick={() => {
                        setSelectedComplaint(c);
                        if (typeof window !== 'undefined' && window.innerWidth < 1024 && hasCoordinates) {
                          setMobileView('map');
                        }
                      }}
                      onKeyDown={(e) => {
                        if (e.key === 'Enter' || e.key === ' ') {
                          e.preventDefault();
                          setSelectedComplaint(c);
                        }
                      }}
                      className={`p-4 rounded-2xl border cursor-pointer transition-all space-y-2 ${
                        isSelected
                          ? 'border-primary bg-surface-container-low ring-1 ring-primary shadow-sm'
                          : 'border-outline-variant/40 bg-surface-container-lowest hover:bg-surface-container-low/40'
                      }`}
                    >
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <div className="flex flex-wrap items-center gap-1.5">
                          <span className="text-[10px] font-bold uppercase tracking-wider px-2 py-0.5 rounded-full bg-surface-container text-tertiary">
                            {mapScope === 'MY' ? 'My Complaint' : 'Public Complaint'}
                          </span>
                          <span className="font-mono text-xs font-bold text-on-surface">#{c.id}</span>
                        </div>
                        <PriorityBadge priority={c.priority} />
                      </div>
                      <h4 className="font-title text-sm font-bold text-on-surface leading-snug">
                        {mapScope === 'MY' && c.title ? c.title : translateCategory(c.category, t)}
                      </h4>
                      <p className="text-xs text-on-surface-variant flex items-center gap-1.5">
                        <span className="material-symbols-outlined text-[15px] text-tertiary shrink-0">
                          {hasCoordinates ? 'location_on' : 'location_off'}
                        </span>
                        <span className="break-words">{c.ward || t('citizenMap.defaultRegion')}</span>
                      </p>
                      <div className="flex flex-wrap items-center justify-between gap-2 pt-2 border-t border-outline-variant/20 text-[11px]">
                        <StatusBadge status={c.status} size="sm" showIcon={false} />
                        {mapScope === 'MY' ? (
                          <Link
                            to={`/citizen/complaints/${c.id}`}
                            onClick={(e) => e.stopPropagation()}
                            className="font-semibold text-primary hover:underline inline-flex items-center gap-0.5"
                          >
                            <span>View Details</span>
                            <span className="material-symbols-outlined text-[14px]">chevron_right</span>
                          </Link>
                        ) : dateStr ? (
                          <span className="text-tertiary font-mono">{dateStr}</span>
                        ) : null}
                      </div>

                      {!hasCoordinates && (
                        <div className="text-[11px] text-amber-800 bg-amber-50 border border-amber-200 px-2.5 py-1 rounded-lg font-medium flex items-center gap-1.5">
                          <span className="material-symbols-outlined text-[14px]">location_off</span>
                          <span>{c.locationSuppressed ? 'Coordinates suppressed (Privacy protected)' : 'Location unavailable'}</span>
                        </div>
                      )}
                    </div>
                  );
                })
              ) : (
                <div className="p-8 text-center text-xs text-tertiary space-y-1">
                  <span className="material-symbols-outlined text-3xl text-slate-300">search_off</span>
                  <p className="font-semibold">{t('citizenMap.noComplaintsFound')}</p>
                  <p className="text-[11px]">{t('citizenMap.tryClearing')}</p>
                </div>
              )}
            </div>
          </div>
        )}

        {/* Real Leaflet Map (8 or 12 cols) */}
        <div
          className={`${
            viewMode === 'map' ? 'lg:col-span-12 flex' : (mobileView === 'list' ? 'hidden lg:flex lg:col-span-8' : 'flex lg:col-span-8')
          } rounded-2xl overflow-hidden shadow-sm border border-outline-variant/30 h-[520px] lg:h-full min-h-[480px] flex-col flex-1`}
        >
          {filtered.length === 0 ? (
            <div className="w-full h-full min-h-[480px] bg-slate-50 flex flex-col items-center justify-center p-6 text-center space-y-2">
              <span className="material-symbols-outlined text-4xl text-slate-300">location_off</span>
              <p className="text-sm font-semibold text-on-surface">{t('citizenMap.noMarkersForFilters')}</p>
              <button
                type="button"
                onClick={() => {
                  setActiveCategory('ALL');
                  setActiveStatus('ALL');
                  setActiveDistrict('ALL');
                  setSearchQuery('');
                }}
                className="px-3.5 py-1.5 bg-primary-container text-white text-xs font-semibold rounded-lg shadow-sm"
              >
                {t('citizenMap.resetFilters')}
              </button>
            </div>
          ) : (
            <TamilNaduOverviewMap
              complaints={filtered}
              selectedComplaintId={selectedComplaint?.id}
              onSelectComplaint={(c) => setSelectedComplaint(c)}
              routeGeometry={activeRouteGeometry}
              getDetailUrl={(c) => mapScope === 'MY' ? `/citizen/complaints/${c.id}` : '/map'}
              height="100%"
            />
          )}
        </div>
      </div>
    </div>
  );
};

export default CitizenIssueMapPage;
