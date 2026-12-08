import React, { useEffect, useRef, useState, useCallback } from 'react';
import { useNavigate } from 'react-router-dom';
import L from 'leaflet';
import 'leaflet/dist/leaflet.css';
import { hasValidCoordinates } from '../../services/complaintService';
import tamilNaduStateGeoJson from '../../data/gis/tamil_nadu_state.json';
import chennaiGccZonesGeoJson from '../../data/gis/chennai_gcc_zones.json';
import { clusterComplaints, createClusterMarkerIcon } from '../../utils/gisClustering';
import { computeDensityHotspots, createHotspotLayerGroup } from '../../utils/gisHeatmap';
import { TAMIL_NADU_DISTRICTS, TN_CENTER, TN_BOUNDS } from '../../constants/tamilNaduDistricts';

const escapeHtml = (str) => {
  if (str === null || str === undefined) return '';
  return String(str)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
};

const resolveComplaintLatLng = (c) => {
  if (!c || c.locationSuppressed) return null;
  const candidates = [
    c.location?.coordinates,
    c.coordinates,
    c.latitude !== undefined && c.longitude !== undefined ? { lat: c.latitude, lng: c.longitude } : null,
    Array.isArray(c.geometry?.coordinates) && c.geometry.coordinates.length >= 2
      ? { lat: c.geometry.coordinates[1], lng: c.geometry.coordinates[0] }
      : null
  ];
  for (const cand of candidates) {
    if (hasValidCoordinates(cand)) {
      const lat = Array.isArray(cand) ? Number(cand[0]) : Number(cand.lat !== undefined ? cand.lat : cand.latitude);
      const lng = Array.isArray(cand) ? Number(cand[1]) : Number(cand.lng !== undefined ? cand.lng : cand.longitude);
      if (Number.isFinite(lat) && Number.isFinite(lng)) {
        return { lat, lng };
      }
    }
  }
  return null;
};

const isComplaintMatch = (c, selectedId) =>
  Boolean(selectedId) && (c.id === selectedId || c.referenceId === selectedId || c.backendId === selectedId);

const buildComplaintPopupElement = (c, detailUrl, navigate) => {
  const safeRef = escapeHtml(c.referenceId || c.id || '');
  const safeCategory = escapeHtml(c.category || 'Civic Infrastructure');
  const safePriority = escapeHtml(c.priority || 'MEDIUM');
  const safeStatus = escapeHtml(String(c.status || 'SUBMITTED').replace(/_/g, ' '));
  const safeLocality = escapeHtml(c.location?.address || c.ward || c.location?.ward || 'Tamil Nadu');
  const submittedText = c.createdAt ? new Date(c.createdAt).toLocaleDateString() : '—';

  const popupContent = document.createElement('div');
  popupContent.className = 'p-1 text-xs font-sans';
  popupContent.innerHTML = `
    <div style="font-family: inherit; min-width: 195px; max-width: 255px;">
      <div style="display: flex; align-items: center; justify-content: space-between; gap: 6px; margin-bottom: 4px;">
        <span style="font-family: monospace; font-size: 11px; font-weight: 700; color: #18232F;">#${safeRef}</span>
        <span style="font-size: 10px; font-weight: 700; padding: 1px 6px; border-radius: 999px; background: ${getPriorityColor(c.priority)}1A; color: ${getPriorityColor(c.priority)};">${safePriority}</span>
      </div>
      <div style="font-size: 11px; color: #137A70; font-weight: 700; text-transform: uppercase; letter-spacing: 0.4px; margin-bottom: 6px;">
        ${safeCategory}
      </div>
      <div style="display: flex; align-items: center; justify-content: space-between; margin-bottom: 4px; font-size: 11px;">
        <span style="color: #667384;">Status:</span>
        <span style="font-weight: 600; color: #18232F;">${safeStatus}</span>
      </div>
      <div style="display: flex; align-items: center; justify-content: space-between; margin-bottom: 4px; font-size: 11px;">
        <span style="color: #667384;">Submitted:</span>
        <span style="font-weight: 600; color: #18232F;">${escapeHtml(submittedText)}</span>
      </div>
      <div style="font-size: 11px; color: #475569; margin-bottom: 6px; line-height: 1.35;">
        <span style="color: #667384;">Locality:</span> <b style="color: #18232F;">${safeLocality}</b>
      </div>
      ${detailUrl ? '<button type="button" data-action="view-detail" style="width: 100%; margin-top: 4px; padding: 5px 8px; border-radius: 6px; background: #137A70; color: #ffffff; font-size: 11px; font-weight: 600; border: none; cursor: pointer;">View Details &rarr;</button>' : ''}
    </div>
  `;
  if (detailUrl) {
    const btn = popupContent.querySelector('[data-action="view-detail"]');
    if (btn) {
      btn.addEventListener('click', (e) => {
        e.preventDefault();
        e.stopPropagation();
        navigate(detailUrl);
      });
    }
  }
  return popupContent;
};

const getStatusStyle = (status) => {
  switch (String(status || 'SUBMITTED').toUpperCase()) {
    case 'RESOLVED':
    case 'CLOSED':
      return { color: '#059669', icon: 'check_circle', label: 'Resolved' };
    case 'IN_PROGRESS':
      return { color: '#0284C7', icon: 'engineering', label: 'In Progress' };
    case 'ASSIGNED':
      return { color: '#7C3AED', icon: 'assignment_ind', label: 'Assigned' };
    case 'RESOLUTION_SUBMITTED':
    case 'PENDING_CITIZEN_CONFIRMATION':
      return { color: '#D97706', icon: 'fact_check', label: 'Awaiting Verification' };
    case 'ESCALATED':
      return { color: '#DC2626', icon: 'crisis_alert', label: 'Escalated' };
    case 'REJECTED':
    case 'REWORK_REQUESTED':
    case 'REOPENED':
      return { color: '#E11D48', icon: 'report_problem', label: 'Rejected / Rework' };
    case 'UNDER_REVIEW':
      return { color: '#2563EB', icon: 'visibility', label: 'Under Review' };
    case 'SUBMITTED':
    default:
      return { color: '#137A70', icon: 'location_on', label: 'Submitted' };
  }
};

const getPriorityColor = (priority) => {
  switch (priority) {
    case 'CRITICAL':
      return '#C63F48';
    case 'HIGH':
      return '#D97706';
    case 'MEDIUM':
      return '#2563EB';
    case 'LOW':
    default:
      return '#137A70';
  }
};

const createComplaintMarkerIcon = (status = 'SUBMITTED', priority = 'HIGH', isSelected = false) => {
  const style = getStatusStyle(status);
  const color = style.color;
  const icon = priority === 'CRITICAL' ? 'priority_high' : style.icon;
  const size = isSelected ? 40 : 32;

  return L.divIcon({
    className: 'custom-complaint-marker',
    html: `
      <div style="
        background-color: ${color};
        width: ${size}px;
        height: ${size}px;
        border-radius: 50% 50% 50% 0;
        transform: rotate(-45deg);
        display: flex;
        align-items: center;
        justify-content: center;
        border: 2px solid white;
        box-shadow: 0 4px 12px rgba(0,0,0,0.35);
        transition: transform 0.2s;
      ">
        <span class="material-symbols-outlined" style="
          transform: rotate(45deg);
          color: white;
          font-size: ${isSelected ? 20 : 16}px;
          line-height: 1;
        ">${icon}</span>
      </div>
    `,
    iconSize: [size, size],
    iconAnchor: [size / 2, size],
    popupAnchor: [0, -size]
  });
};

export const TamilNaduOverviewMap = ({
  complaints = [],
  selectedComplaintId = null,
  onSelectComplaint = null,
  searchedLocation = null,
  routeGeometry = null,
  height = '100%',
  detailRoutePrefix = '/officer/complaints',
  getDetailUrl = null
}) => {
  const navigate = useNavigate();
  const mapContainerRef = useRef(null);
  const mapInstanceRef = useRef(null);
  const markersGroupRef = useRef(null);
  const searchMarkerRef = useRef(null);
  const stateLayerRef = useRef(null);
  const zonesLayerRef = useRef(null);
  const heatmapLayerRef = useRef(null);
  const routeLayerRef = useRef(null);
  const lastViewportKeyRef = useRef('');

  const [tileError, setTileError] = useState(false);
  const [showStateBoundary, setShowStateBoundary] = useState(false);
  const [showGccZones, setShowGccZones] = useState(true);
  const [enableClustering, setEnableClustering] = useState(true);
  const [showHeatmap, setShowHeatmap] = useState(false);
  const [currentZoom, setCurrentZoom] = useState(7);
  const [selectedDistrict, setSelectedDistrict] = useState('');
  const [mobileControlsOpen, setMobileControlsOpen] = useState(false);

  // Initialize Map
  useEffect(() => {
    if (!mapContainerRef.current) return;

    if (!mapInstanceRef.current) {
      // Centered on Tamil Nadu
      const map = L.map(mapContainerRef.current, {
        center: [11.1271, 78.6569], // Tamil Nadu geographic center
        zoom: 7,
        zoomControl: false,
        attributionControl: true
      });
      L.control.zoom({ position: 'bottomright' }).addTo(map);

      // Standard OpenStreetMap Tile Layer
      const tileLayer = L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
        attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors',
        maxZoom: 19
      });

      tileLayer.on('tileerror', () => {
        setTileError(true);
      });

      tileLayer.addTo(map);

      map.on('zoomend', () => {
        setCurrentZoom(map.getZoom());
      });

      const markersGroup = L.layerGroup().addTo(map);
      markersGroupRef.current = markersGroup;
      mapInstanceRef.current = map;
    }

    const map = mapInstanceRef.current;

    // Invalidate size on mount and after layout paints
    const timer1 = setTimeout(() => {
      if (map) map.invalidateSize();
    }, 150);

    const timer2 = setTimeout(() => {
      if (map) map.invalidateSize();
    }, 450);

    // Watch for size changes (split view toggling, window resize)
    let resizeObserver = null;
    if (mapContainerRef.current && window.ResizeObserver) {
      resizeObserver = new ResizeObserver(() => {
        if (mapInstanceRef.current) {
          mapInstanceRef.current.invalidateSize();
        }
      });
      resizeObserver.observe(mapContainerRef.current);
    }

    return () => {
      clearTimeout(timer1);
      clearTimeout(timer2);
      if (resizeObserver) resizeObserver.disconnect();
      if (mapInstanceRef.current) {
        mapInstanceRef.current.remove();
        mapInstanceRef.current = null;
      }
    };
  }, []);

  // Update Markers when complaints or selection changes
  useEffect(() => {
    if (!mapInstanceRef.current || !markersGroupRef.current) return;

    const map = mapInstanceRef.current;
    map.invalidateSize();

    const markersGroup = markersGroupRef.current;
    markersGroup.clearLayers();

    const bounds = [];
    let selectedMarker = null;

    const validComplaints = complaints
      .map((c) => {
        const coords = resolveComplaintLatLng(c);
        if (!coords) return null;
        return coords === c.location?.coordinates
          ? c
          : { ...c, location: { ...(c.location || {}), coordinates: coords } };
      })
      .filter(Boolean);

    const resolveDetail = (c) => (typeof getDetailUrl === 'function' ? getDetailUrl(c) : null);

    if (enableClustering) {
      const clusters = clusterComplaints(validComplaints, map.getZoom(), 45);
      clusters.forEach((item) => {
        if (item.isCluster) {
          const hasSelected = selectedComplaintId && item.items.some((i) => isComplaintMatch(i, selectedComplaintId));
          const marker = L.marker([item.lat, item.lng], {
            icon: createClusterMarkerIcon(item, hasSelected, L),
            zIndexOffset: hasSelected ? 1200 : 400
          });

          const clusterPopup = document.createElement('div');
          clusterPopup.className = 'p-1 text-xs font-sans';
          clusterPopup.innerHTML = `
            <div style="font-family: inherit; min-width: 160px;">
              <div style="font-size: 12px; font-weight: 700; color: #137A70; margin-bottom: 4px;">
                ${item.count} Complaints Cluster
              </div>
              <div style="font-size: 11px; color: #667384; margin-bottom: 6px;">
                Highest Severity: <b style="color: #18232F;">${escapeHtml(item.highestPriority)}</b>
              </div>
              <div style="font-size: 10px; color: #94A3B8;">
                Click bubble to zoom into this cluster
              </div>
            </div>
          `;
          marker.bindPopup(clusterPopup);

          marker.on('click', () => {
            map.flyTo([item.lat, item.lng], Math.min(map.getZoom() + 2, 17), { duration: 0.8 });
          });

          markersGroup.addLayer(marker);
          bounds.push([item.lat, item.lng]);
        } else {
          const c = item.complaint;
          const isSelected = isComplaintMatch(c, selectedComplaintId);
          const marker = L.marker([item.lat, item.lng], {
            icon: createComplaintMarkerIcon(c.status, c.priority, isSelected),
            zIndexOffset: isSelected ? 1000 : 100
          });

          marker.bindPopup(buildComplaintPopupElement(c, resolveDetail(c), navigate), { maxWidth: 260 });

          marker.on('click', () => {
            if (onSelectComplaint) {
              onSelectComplaint(c);
            }
          });

          markersGroup.addLayer(marker);
          bounds.push([item.lat, item.lng]);

          if (isSelected) {
            selectedMarker = marker;
          }
        }
      });
    } else {
      validComplaints.forEach((c) => {
        const lat = Number(c.location?.coordinates?.lat);
        const lng = Number(c.location?.coordinates?.lng);
        const isSelected = isComplaintMatch(c, selectedComplaintId);
        const marker = L.marker([lat, lng], {
          icon: createComplaintMarkerIcon(c.status, c.priority, isSelected),
          zIndexOffset: isSelected ? 1000 : 100
        });

        marker.bindPopup(buildComplaintPopupElement(c, resolveDetail(c), navigate), { maxWidth: 260 });

        marker.on('click', () => {
          if (onSelectComplaint) {
            onSelectComplaint(c);
          }
        });

        markersGroup.addLayer(marker);
        bounds.push([lat, lng]);

        if (isSelected) {
          selectedMarker = marker;
        }
      });
    }

    const viewportKey = `${selectedComplaintId || ''}|${complaints.map((c) => c.id).join(',')}`;
    const shouldUpdateViewport = viewportKey !== lastViewportKeyRef.current;

    // Fly to selected complaint or fit bounds only when selection/data changes (never on user zoom)
    if (shouldUpdateViewport) {
      lastViewportKeyRef.current = viewportKey;
      if (selectedComplaintId) {
        const selected = validComplaints.find((c) => isComplaintMatch(c, selectedComplaintId));
        const lat = Number(selected?.location?.coordinates?.lat);
        const lng = Number(selected?.location?.coordinates?.lng);
        if (!isNaN(lat) && !isNaN(lng) && mapContainerRef.current && mapContainerRef.current.clientWidth > 0 && mapContainerRef.current.clientHeight > 0) {
          try {
            map.invalidateSize();
            const sz = map.getSize();
            if (sz && sz.x > 0 && sz.y > 0) {
              map.flyTo([lat, lng], 14, { duration: 1.0 });
            }
          } catch (_) {
            try { map.setView([lat, lng], 14); } catch (_) {}
          }
          if (selectedMarker) {
            setTimeout(() => {
              selectedMarker.openPopup();
            }, 350);
          }
        }
      } else if (bounds.length > 0 && mapContainerRef.current && mapContainerRef.current.clientWidth > 0 && mapContainerRef.current.clientHeight > 0) {
        try {
          map.invalidateSize();
          map.fitBounds(bounds, { padding: [50, 50], maxZoom: 13 });
        } catch (e) {
          // ignore bound edge cases
        }
      }
    }
  }, [complaints, selectedComplaintId, enableClustering, currentZoom]);

  const handleSelectDistrict = (districtName) => {
    setSelectedDistrict(districtName);
    const d = TAMIL_NADU_DISTRICTS.find((dist) => dist.name === districtName);
    if (d && mapInstanceRef.current && mapContainerRef.current && mapContainerRef.current.clientWidth > 0 && mapContainerRef.current.clientHeight > 0) {
      mapInstanceRef.current.flyTo([d.lat, d.lng], d.zoom, { duration: 1.2 });
    }
  };

  const handleResetToState = () => {
    setSelectedDistrict('');
    if (mapInstanceRef.current && mapContainerRef.current && mapContainerRef.current.clientWidth > 0 && mapContainerRef.current.clientHeight > 0) {
      mapInstanceRef.current.flyTo([TN_CENTER.lat, TN_CENTER.lng], TN_CENTER.zoom, { duration: 1.2 });
    }
  };

  // Handle external searched location pin
  useEffect(() => {
    if (!mapInstanceRef.current) return;
    const map = mapInstanceRef.current;

    if (searchMarkerRef.current) {
      searchMarkerRef.current.remove();
      searchMarkerRef.current = null;
    }

    if (searchedLocation?.lat && searchedLocation?.lng) {
      const { lat, lng, label } = searchedLocation;
      const searchIcon = L.divIcon({
        className: 'custom-search-marker',
        html: `
          <div style="
            background-color: #8B5CF6;
            width: 36px;
            height: 36px;
            border-radius: 50% 50% 50% 0;
            transform: rotate(-45deg);
            display: flex;
            align-items: center;
            justify-content: center;
            border: 2px solid white;
            box-shadow: 0 4px 14px rgba(139, 92, 246, 0.5);
          ">
            <span class="material-symbols-outlined" style="
              transform: rotate(45deg);
              color: white;
              font-size: 20px;
            ">search</span>
          </div>
        `,
        iconSize: [36, 36],
        iconAnchor: [18, 36]
      });

      const safeLabel = escapeHtml(label || `${lat.toFixed(4)}, ${lng.toFixed(4)}`);
      const marker = L.marker([lat, lng], { icon: searchIcon, zIndexOffset: 2000 })
        .addTo(map)
        .bindPopup(`<b>Searched Location:</b><br/>${safeLabel}`)
        .openPopup();

      searchMarkerRef.current = marker;
      if (mapContainerRef.current && mapContainerRef.current.clientWidth > 0 && mapContainerRef.current.clientHeight > 0) {
        map.flyTo([lat, lng], 15, { duration: 1.2 });
      }
    }
  }, [searchedLocation]);

  // Manage Heatmap Density Layer
  useEffect(() => {
    if (!mapInstanceRef.current) return;
    const map = mapInstanceRef.current;

    if (heatmapLayerRef.current) {
      if (map.hasLayer(heatmapLayerRef.current)) {
        map.removeLayer(heatmapLayerRef.current);
      }
      heatmapLayerRef.current = null;
    }

    if (showHeatmap && complaints.length > 0) {
      const cellRadius = currentZoom <= 8 ? 8000 : (currentZoom <= 10 ? 2500 : (currentZoom <= 12 ? 900 : 400));
      const hotspots = computeDensityHotspots(complaints, cellRadius);
      const layer = createHotspotLayerGroup(hotspots, L, currentZoom);
      if (layer) {
        layer.addTo(map);
        heatmapLayerRef.current = layer;
      }
    }
  }, [showHeatmap, complaints, currentZoom]);

  // Render Civic Navigation Route Polyline
  useEffect(() => {
    if (!mapInstanceRef.current) return;
    const map = mapInstanceRef.current;

    if (routeLayerRef.current) {
      if (map.hasLayer(routeLayerRef.current)) {
        map.removeLayer(routeLayerRef.current);
      }
      routeLayerRef.current = null;
    }

    if (Array.isArray(routeGeometry) && routeGeometry.length > 1) {
      const poly = L.polyline(routeGeometry, {
        color: '#0F766E',
        weight: 5,
        opacity: 0.85
      }).addTo(map);
      routeLayerRef.current = poly;
      if (mapContainerRef.current && mapContainerRef.current.clientWidth > 0 && mapContainerRef.current.clientHeight > 0) {
        try {
          map.invalidateSize();
          map.fitBounds(poly.getBounds(), { padding: [45, 45] });
        } catch (_) {}
      }
    }
  }, [routeGeometry]);
  useEffect(() => {
    if (!mapInstanceRef.current) return;
    const map = mapInstanceRef.current;

    // 1. Tamil Nadu State Boundary Layer
    if (showStateBoundary) {
      if (!stateLayerRef.current && tamilNaduStateGeoJson) {
        stateLayerRef.current = L.geoJSON(tamilNaduStateGeoJson, {
          style: {
            color: '#2563EB',
            weight: 2,
            dashArray: '6, 6',
            fillColor: '#3B82F6',
            fillOpacity: 0.05
          },
          onEachFeature: (feature, layer) => {
            const name = feature?.properties?.stateName || 'Tamil Nadu';
            layer.bindTooltip(`<b>${escapeHtml(name)} State Boundary</b><br/><span style="font-size:10px;color:#64748B;">Survey of India / Bharat Maps</span>`, { sticky: true });
          }
        });
      }
      if (stateLayerRef.current && !map.hasLayer(stateLayerRef.current)) {
        stateLayerRef.current.addTo(map);
      }
    } else {
      if (stateLayerRef.current && map.hasLayer(stateLayerRef.current)) {
        map.removeLayer(stateLayerRef.current);
      }
    }

    // 2. Chennai GCC Zones Boundary Layer
    if (showGccZones) {
      if (!zonesLayerRef.current && chennaiGccZonesGeoJson) {
        zonesLayerRef.current = L.geoJSON(chennaiGccZonesGeoJson, {
          style: () => ({
            color: '#0D9488',
            weight: 1.5,
            fillColor: '#14B8A6',
            fillOpacity: 0.10
          }),
          onEachFeature: (feature, layer) => {
            const zNum = feature?.properties?.zoneNumber || '';
            const zName = feature?.properties?.zoneName || '';
            const wardCount = feature?.properties?.coveredWards?.length || 0;
            layer.bindTooltip(`<b>Zone ${escapeHtml(zNum)}: ${escapeHtml(zName)}</b><br/><span style="font-size:10px;color:#64748B;">GCC Planning Division (${wardCount} wards)</span>`, { sticky: true });
          }
        });
      }
      if (zonesLayerRef.current && !map.hasLayer(zonesLayerRef.current)) {
        zonesLayerRef.current.addTo(map);
      }
    } else {
      if (zonesLayerRef.current && map.hasLayer(zonesLayerRef.current)) {
        map.removeLayer(zonesLayerRef.current);
      }
    }
  }, [showStateBoundary, showGccZones]);

  return (
    <div
      style={{ height: height || '100%', minHeight: '480px' }}
      className="relative w-full h-full min-h-[480px] flex-1 rounded-2xl overflow-hidden border border-[#E2E7ED] shadow-sm bg-slate-100 flex flex-col"
    >
      <div
        ref={mapContainerRef}
        style={{ height: '100%', width: '100%', minHeight: '480px' }}
        className="w-full h-full min-h-[480px] z-0 flex-1"
      />

      {/* Mobile Collapsible Map Controls Button */}
      <button
        type="button"
        onMouseDown={(e) => e.stopPropagation()}
        onTouchStart={(e) => e.stopPropagation()}
        onClick={(e) => {
          e.stopPropagation();
          setMobileControlsOpen((prev) => !prev);
        }}
        aria-expanded={mobileControlsOpen}
        className="sm:hidden absolute top-3 left-3 z-[1000] inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-white dark:bg-[#111a2b] text-on-surface text-xs font-semibold border border-outline-variant/40 shadow-md"
      >
        <span className="material-symbols-outlined text-[16px] text-teal-600">tune</span>
        <span>{mobileControlsOpen ? 'Hide Map Controls' : 'Map Controls'}</span>
      </button>

      {/* GIS Controls: Boundaries, Clusters, and District Jump */}
      <div
        onMouseDown={(e) => e.stopPropagation()}
        onTouchStart={(e) => e.stopPropagation()}
        className={`${mobileControlsOpen ? 'flex top-12 flex-wrap z-[1000]' : 'hidden sm:flex top-3 z-10'} absolute left-3 right-3 max-w-[calc(100%-1.5rem)] bg-white dark:bg-[#111a2b] text-on-surface px-2.5 py-1.5 rounded-xl border border-outline-variant/40 shadow-md items-center gap-2 text-xs overflow-x-auto whitespace-nowrap`}
      >
        <span className="font-semibold text-on-surface flex items-center gap-1">
          <span className="material-symbols-outlined text-[16px] text-teal-600">layers</span>
          <span>Boundaries:</span>
        </span>
        <button
          type="button"
          aria-pressed={showStateBoundary}
          onClick={() => setShowStateBoundary((prev) => !prev)}
          className={`min-h-[32px] px-2.5 py-1 rounded text-[11px] font-medium transition-colors ${
            showStateBoundary
              ? 'bg-blue-100 text-blue-700 border border-blue-300'
              : 'bg-slate-100 text-slate-600 hover:bg-slate-200'
          }`}
        >
          TN State
        </button>
        <button
          type="button"
          aria-pressed={showGccZones}
          onClick={() => setShowGccZones((prev) => !prev)}
          className={`min-h-[32px] px-2.5 py-1 rounded text-[11px] font-medium transition-colors ${
            showGccZones
              ? 'bg-teal-100 text-teal-700 border border-teal-300'
              : 'bg-slate-100 text-slate-600 hover:bg-slate-200'
          }`}
        >
          GCC Zones (15)
        </button>

        <span className="text-slate-300">|</span>

        {/* Cluster Toggle */}
        <button
          type="button"
          aria-pressed={enableClustering}
          onClick={() => setEnableClustering((prev) => !prev)}
          className={`min-h-[32px] px-2.5 py-1 rounded text-[11px] font-medium transition-colors flex items-center gap-1 ${
            enableClustering
              ? 'bg-purple-100 text-purple-700 border border-purple-300'
              : 'bg-slate-100 text-slate-600 hover:bg-slate-200'
          }`}
          title="Group nearby complaint markers into clusters"
        >
          <span className="material-symbols-outlined text-[14px]">
            {enableClustering ? 'bubble_chart' : 'scatter_plot'}
          </span>
          <span>{enableClustering ? 'Clusters ON' : 'Clusters OFF'}</span>
        </button>

        <span className="text-slate-300">|</span>

        {/* Heatmap Toggle */}
        <button
          type="button"
          aria-pressed={showHeatmap}
          onClick={() => setShowHeatmap((prev) => !prev)}
          className={`min-h-[32px] px-2.5 py-1 rounded text-[11px] font-medium transition-colors flex items-center gap-1 ${
            showHeatmap
              ? 'bg-rose-100 text-rose-700 border border-rose-300'
              : 'bg-slate-100 text-slate-600 hover:bg-slate-200'
          }`}
          title="Highlight high-density complaint clusters with thermal hotspot circles"
        >
          <span className="material-symbols-outlined text-[14px]">
            {showHeatmap ? 'local_fire_department' : 'whatshot'}
          </span>
          <span>{showHeatmap ? 'Heatmap ON' : 'Heatmap'}</span>
        </button>

        <span className="text-slate-300">|</span>

        {/* District Jump Dropdown */}
        <div className="flex flex-wrap items-center gap-1 max-w-full">
          <select
            value={selectedDistrict}
            aria-label="Focus map on Tamil Nadu district"
            onChange={(e) => handleSelectDistrict(e.target.value)}
            className="min-h-[32px] max-w-[170px] px-2 py-1 rounded text-[11px] bg-surface-container-low text-on-surface font-medium border border-outline-variant/40 focus:outline-none"
            title="Focus map on Tamil Nadu district"
          >
            <option value="">Jump to District (38)...</option>
            {TAMIL_NADU_DISTRICTS.map((d) => (
              <option key={d.name} value={d.name}>
                {d.name} ({d.region})
              </option>
            ))}
          </select>
          <button
            type="button"
            onClick={handleResetToState}
            className="min-h-[32px] px-2.5 py-1 rounded text-[11px] bg-surface-container-low hover:bg-surface-container text-on-surface font-medium transition-colors"
            title="Reset map view to full Tamil Nadu state"
          >
            Fit TN
          </button>
        </div>
      </div>

      {tileError && (
        <div className="absolute top-3 right-3 bg-amber-600/90 text-white px-3 py-1.5 rounded-lg text-xs font-semibold z-10 shadow">
          Demonstration Tile Server · High Traffic Mode
        </div>
      )}

      {/* Tamil Nadu Watermark & Status Legend */}
      <div className="absolute bottom-3 left-3 right-14 flex flex-wrap items-center gap-2 z-10 pointer-events-none">
        <div className="bg-white dark:bg-[#111a2b] px-3 py-1.5 rounded-xl text-xs text-on-surface border border-outline-variant/40 shadow-md flex items-center gap-2 pointer-events-auto">
          <span className="w-2 h-2 rounded-full bg-emerald-500 animate-pulse" />
          <span className="font-semibold">Tamil Nadu Geographic Grid</span>
          <span className="text-on-surface-variant text-[11px] font-mono">({complaints.length} pinpoints)</span>
        </div>
        <div className="hidden sm:flex bg-white/95 dark:bg-[#111a2b]/95 px-2.5 py-1 rounded-xl text-[10px] text-on-surface-variant border border-outline-variant/40 shadow-sm items-center gap-2.5 pointer-events-auto">
          <span className="inline-flex items-center gap-1"><span className="w-2 h-2 rounded-full bg-[#137A70]" />Submitted</span>
          <span className="inline-flex items-center gap-1"><span className="w-2 h-2 rounded-full bg-[#7C3AED]" />Assigned</span>
          <span className="inline-flex items-center gap-1"><span className="w-2 h-2 rounded-full bg-[#0284C7]" />In Progress</span>
          <span className="inline-flex items-center gap-1"><span className="w-2 h-2 rounded-full bg-[#D97706]" />Verify</span>
          <span className="inline-flex items-center gap-1"><span className="w-2 h-2 rounded-full bg-[#059669]" />Resolved</span>
          <span className="inline-flex items-center gap-1"><span className="w-2 h-2 rounded-full bg-[#DC2626]" />Escalated</span>
        </div>
      </div>
    </div>
  );
};

export default TamilNaduOverviewMap;
