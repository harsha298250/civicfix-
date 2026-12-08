import React, { useState, useMemo, useEffect, useRef } from 'react';
import { useTranslation } from '../../context/LanguageContext';
import { geolocationService } from '../../services/geolocationService';
import { fetchOsrmRoutes, findIssuesAlongRoute, searchNominatimPlaces } from '../../utils/civicNavigation';

const LocationAutocompleteInput = ({
  id,
  label,
  placeholder,
  value,
  selectedCoords,
  onChangeText,
  onSelectPlace,
  onClear,
  rightAddon
}) => {
  const [suggestions, setSuggestions] = useState([]);
  const [searching, setSearching] = useState(false);
  const [open, setOpen] = useState(false);
  const [activeIndex, setActiveIndex] = useState(-1);
  const [lookupError, setLookupError] = useState('');
  const [retryNonce, setRetryNonce] = useState(0);
  const reqSeqRef = useRef(0);

  useEffect(() => {
    const trimmed = String(value || '').trim();
    if (selectedCoords || trimmed.length < 2) {
      setSuggestions([]);
      setSearching(false);
      setLookupError('');
      return;
    }

    const seq = ++reqSeqRef.current;
    const controller = new AbortController();
    setSearching(true);
    setLookupError('');

    const timer = setTimeout(async () => {
      const res = await searchNominatimPlaces(trimmed, controller.signal);
      if (seq !== reqSeqRef.current || res.aborted) return;
      setSearching(false);
      if (res.ok) {
        setSuggestions(res.results);
        setOpen(true);
        setActiveIndex(-1);
      } else {
        setSuggestions([]);
        setLookupError(res.error || 'No suggestions available');
      }
    }, 350);

    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [value, selectedCoords, retryNonce]);

  const handleKeyDown = (e) => {
    if (!open || suggestions.length === 0) return;
    if (e.key === 'ArrowDown') {
      e.preventDefault();
      setActiveIndex((prev) => (prev + 1) % suggestions.length);
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      setActiveIndex((prev) => (prev <= 0 ? suggestions.length - 1 : prev - 1));
    } else if (e.key === 'Enter' && activeIndex >= 0 && suggestions[activeIndex]) {
      e.preventDefault();
      const chosen = suggestions[activeIndex];
      onSelectPlace(chosen);
      setOpen(false);
      setSuggestions([]);
    } else if (e.key === 'Escape') {
      setOpen(false);
    }
  };

  return (
    <div className="relative space-y-1">
      <label htmlFor={id} className="block text-[11px] font-semibold text-on-surface">
        {label}
      </label>
      <div className="flex gap-1.5">
        <div className="relative flex-1">
          <input
            id={id}
            type="text"
            role="combobox"
            aria-expanded={open && suggestions.length > 0}
            aria-autocomplete="list"
            aria-controls={`${id}-listbox`}
            placeholder={placeholder}
            value={value}
            onChange={(e) => {
              onChangeText(e.target.value);
              setOpen(true);
            }}
            onFocus={() => {
              if (suggestions.length > 0) setOpen(true);
            }}
            onKeyDown={handleKeyDown}
            className="w-full pl-3 pr-8 py-2 bg-surface-container-low rounded-xl text-xs text-on-surface border border-outline-variant/30"
          />
          {searching && (
            <span className="material-symbols-outlined animate-spin text-[15px] text-primary absolute right-2.5 top-2.5">
              progress_activity
            </span>
          )}
          {!searching && value && (
            <button
              type="button"
              onClick={() => {
                onClear();
                setSuggestions([]);
                setOpen(false);
              }}
              aria-label={`Clear ${label}`}
              className="absolute right-2 top-2 text-tertiary hover:text-on-surface"
            >
              <span className="material-symbols-outlined text-[16px]">close</span>
            </button>
          )}
        </div>
        {rightAddon}
      </div>

      {selectedCoords && (
        <p className="text-[10px] text-emerald-700 dark:text-emerald-300 font-mono">
          ✓ {selectedCoords.lat.toFixed(4)}, {selectedCoords.lng.toFixed(4)}
        </p>
      )}
      {lookupError && !selectedCoords && (
        <div className="flex items-center justify-between gap-2 text-[10px] text-amber-700 dark:text-amber-300">
          <span>{lookupError}</span>
          <button
            type="button"
            onClick={() => setRetryNonce((n) => n + 1)}
            className="font-semibold underline hover:text-primary shrink-0"
          >
            Retry
          </button>
        </div>
      )}

      {open && !selectedCoords && suggestions.length > 0 && (
        <ul
          id={`${id}-listbox`}
          role="listbox"
          className="absolute z-30 left-0 right-0 mt-1 max-h-52 overflow-y-auto bg-white dark:bg-[#111a2b] border border-outline-variant/40 rounded-xl shadow-lg divide-y divide-outline-variant/20"
        >
          {suggestions.map((item, idx) => (
            <li
              key={item.id}
              role="option"
              aria-selected={idx === activeIndex}
              onMouseDown={(e) => {
                e.preventDefault();
                onSelectPlace(item);
                setOpen(false);
                setSuggestions([]);
              }}
              className={`px-3 py-2 cursor-pointer text-left ${
                idx === activeIndex
                  ? 'bg-primary/10 text-primary'
                  : 'hover:bg-surface-container-low text-on-surface'
              }`}
            >
              <div className="font-semibold text-xs truncate">{item.name}</div>
              <div className="text-[10px] text-on-surface-variant truncate">{item.locality}</div>
            </li>
          ))}
        </ul>
      )}

      {open && !searching && !selectedCoords && String(value || '').trim().length >= 2 && suggestions.length === 0 && !lookupError && (
        <div className="absolute z-30 left-0 right-0 mt-1 px-3 py-2 bg-white dark:bg-[#111a2b] border border-outline-variant/40 rounded-xl shadow-md text-[11px] text-tertiary">
          No matching Tamil Nadu / India locations found.
        </div>
      )}
    </div>
  );
};

export const CivicNavigationPanel = ({ complaints = [], onRouteChange, onSelectComplaint }) => {
  const { t } = useTranslation();
  const [startQuery, setStartQuery] = useState('');
  const [endQuery, setEndQuery] = useState('');
  const [startCoords, setStartCoords] = useState(null);
  const [endCoords, setEndCoords] = useState(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [routes, setRoutes] = useState([]);
  const [selectedRouteId, setSelectedRouteId] = useState(null);

  const selectedRoute = useMemo(
    () => routes.find((r) => r.id === selectedRouteId) || routes[0] || null,
    [routes, selectedRouteId]
  );

  const routeIssues = useMemo(
    () => (selectedRoute ? findIssuesAlongRoute(selectedRoute.latLngs, complaints, 250) : []),
    [selectedRoute, complaints]
  );

  const handleUseCurrentGps = async () => {
    setError('');
    setLoading(true);
    try {
      const pos = await geolocationService.getCurrentPosition();
      setStartCoords({ lat: pos.lat, lng: pos.lng });
      setStartQuery(`${pos.lat.toFixed(4)}, ${pos.lng.toFixed(4)} (GPS)`);
    } catch (err) {
      setError(err?.message || 'Location permission denied. Enter a starting address manually.');
    } finally {
      setLoading(false);
    }
  };

  const handleCalculateRoute = async (e) => {
    e.preventDefault();
    setError('');
    if ((!startCoords && !startQuery.trim()) || (!endCoords && !endQuery.trim())) {
      setError('Please provide both a starting location and destination.');
      return;
    }

    setLoading(true);
    try {
      let origin = startCoords;
      if (!origin) {
        const sLoc = await geolocationService.searchLocation(startQuery.trim());
        if (!sLoc?.lat || !sLoc?.lng) {
          setError('Could not locate starting address in Tamil Nadu.');
          setLoading(false);
          return;
        }
        origin = { lat: sLoc.lat, lng: sLoc.lng };
        setStartCoords(origin);
      }

      let destination = endCoords;
      if (!destination) {
        const dLoc = await geolocationService.searchLocation(endQuery.trim());
        if (!dLoc?.lat || !dLoc?.lng) {
          setError('Could not locate destination address in Tamil Nadu.');
          setLoading(false);
          return;
        }
        destination = { lat: dLoc.lat, lng: dLoc.lng };
        setEndCoords(destination);
      }

      const res = await fetchOsrmRoutes(origin, destination);
      if (!res.ok) {
        setRoutes([]);
        setSelectedRouteId(null);
        if (onRouteChange) onRouteChange(null);
        setError(res.error);
        return;
      }

      setRoutes(res.routes);
      setSelectedRouteId(res.routes[0].id);
      if (onRouteChange) onRouteChange(res.routes[0].latLngs);
    } catch (err) {
      setError(err?.message || 'Unable to calculate route right now.');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="bg-surface-container-lowest rounded-2xl p-4 shadow-sm border border-outline-variant/30 space-y-3 text-xs" data-testid="civic-navigation-panel">
      <div className="flex items-center justify-between">
        <div className="flex items-center gap-2">
          <span className="material-symbols-outlined text-primary-container text-[20px]">directions</span>
          <h3 className="font-title font-bold text-sm text-on-surface">{t('publicMap.routePlannerTitle') || 'Civic Route Planner (OSRM)'}</h3>
        </div>
        {routes.length > 0 && (
          <button
            type="button"
            onClick={() => {
              setRoutes([]);
              setSelectedRouteId(null);
              if (onRouteChange) onRouteChange(null);
            }}
            className="text-[11px] font-semibold text-tertiary hover:text-on-surface"
          >
            {t('publicMap.clearRoute') || 'Clear Route'}
          </button>
        )}
      </div>

      <form onSubmit={handleCalculateRoute} className="grid grid-cols-1 sm:grid-cols-12 gap-2 items-start">
        <div className="sm:col-span-4">
          <LocationAutocompleteInput
            id="nav-start"
            label={t('publicMap.startLocation') || 'Start Location'}
            placeholder="e.g. Anna Nagar, Chennai"
            value={startQuery}
            selectedCoords={startCoords}
            onChangeText={(txt) => {
              setStartQuery(txt);
              setStartCoords(null);
            }}
            onSelectPlace={(place) => {
              setStartQuery(place.name);
              setStartCoords({ lat: place.lat, lng: place.lng });
            }}
            onClear={() => {
              setStartQuery('');
              setStartCoords(null);
            }}
            rightAddon={
              <button
                type="button"
                onClick={handleUseCurrentGps}
                disabled={loading}
                title="Use current GPS"
                aria-label="Use current GPS for start location"
                className="px-2.5 py-2 rounded-xl bg-surface-container hover:bg-primary-container hover:text-white text-on-surface border border-outline-variant/30 shrink-0"
              >
                <span className="material-symbols-outlined text-[16px]">my_location</span>
              </button>
            }
          />
        </div>

        <div className="sm:col-span-1 flex items-center justify-center sm:pt-5">
          <button
            type="button"
            onClick={() => {
              setStartQuery(endQuery);
              setEndQuery(startQuery);
              setStartCoords(endCoords);
              setEndCoords(startCoords);
            }}
            title="Swap start and destination"
            aria-label="Swap start and destination locations"
            className="min-w-[36px] min-h-[36px] rounded-xl bg-surface-container-low hover:bg-surface-container border border-outline-variant/40 text-on-surface flex items-center justify-center"
          >
            <span className="material-symbols-outlined text-[18px]">swap_horiz</span>
          </button>
        </div>

        <div className="sm:col-span-5">
          <LocationAutocompleteInput
            id="nav-end"
            label={t('publicMap.destination') || 'Destination'}
            placeholder="e.g. Guindy, Chennai"
            value={endQuery}
            selectedCoords={endCoords}
            onChangeText={(txt) => {
              setEndQuery(txt);
              setEndCoords(null);
            }}
            onSelectPlace={(place) => {
              setEndQuery(place.name);
              setEndCoords({ lat: place.lat, lng: place.lng });
            }}
            onClear={() => {
              setEndQuery('');
              setEndCoords(null);
            }}
          />
        </div>

        <div className="sm:col-span-2 sm:pt-[19px]">
          <button
            type="submit"
            disabled={loading}
            className="w-full py-2 px-3 rounded-xl bg-[#137A70] hover:bg-[#0F625B] text-white font-semibold text-xs transition-colors disabled:opacity-60"
          >
            {loading ? (t('publicMap.routing') || 'Routing...') : (t('publicMap.findRoute') || 'Find Route')}
          </button>
        </div>
      </form>

      {error && (
        <div role="alert" className="p-2.5 rounded-xl bg-red-50 border border-red-200 text-red-700 text-[11px]">
          {error}
        </div>
      )}

      {routes.length > 0 && (
        <div className="space-y-2.5 pt-2 border-t border-outline-variant/30">
          <div className="flex flex-wrap gap-2">
            {routes.map((r) => (
              <button
                key={r.id}
                type="button"
                onClick={() => {
                  setSelectedRouteId(r.id);
                  if (onRouteChange) onRouteChange(r.latLngs);
                }}
                className={`px-3 py-1.5 rounded-xl border text-left transition-all ${
                  selectedRoute?.id === r.id
                    ? 'bg-teal-50 border-teal-400 text-teal-900 font-semibold'
                    : 'bg-surface-container-low border-outline-variant/30 text-on-surface hover:bg-surface-container'
                }`}
              >
                <div>{r.label}</div>
                <div className="text-[10px] text-tertiary">
                  {r.distanceKm} km · ~{r.durationMin ?? r.durationMinutes ?? '—'} min
                </div>
              </button>
            ))}
          </div>

          <div className="space-y-1.5">
            <p className="font-semibold text-on-surface text-[11px]">
              Reported Civic Issues Within 250m of Route ({routeIssues.length})
            </p>
            {routeIssues.length === 0 ? (
              <p className="text-tertiary text-[11px]">No coordinate-verified civic issues detected within 250m of this route.</p>
            ) : (
              <div className="grid grid-cols-1 md:grid-cols-2 gap-2 max-h-44 overflow-y-auto">
                {routeIssues.map((item) => (
                  <button
                    key={item.complaint.id}
                    type="button"
                    onClick={() => onSelectComplaint && onSelectComplaint(item.complaint)}
                    className="p-2 rounded-xl border border-outline-variant/30 bg-surface-container-low/60 hover:bg-surface-container text-left flex items-center justify-between gap-2"
                  >
                    <div className="min-w-0">
                      <div className="font-bold text-on-surface truncate">
                        #{item.complaint.id} · {item.complaint.category}
                      </div>
                      <div className="text-[10px] text-tertiary truncate">
                        {item.distanceMeters}m from route · {item.complaint.ward || 'Tamil Nadu'}
                      </div>
                    </div>
                    <span
                      className={`px-2 py-0.5 rounded text-[10px] font-semibold shrink-0 ${
                        item.tier === 'RESOLVED'
                          ? 'bg-emerald-50 text-emerald-700 border border-emerald-200'
                          : item.tier === 'VERIFIED_HAZARD'
                            ? 'bg-red-50 text-red-700 border border-red-200'
                            : item.tier === 'VERIFIED_ACTIVE'
                              ? 'bg-amber-50 text-amber-800 border border-amber-200'
                              : 'bg-slate-100 text-slate-700 border border-slate-200'
                      }`}
                    >
                      {item.label}
                    </span>
                  </button>
                ))}
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
};

export default CivicNavigationPanel;
