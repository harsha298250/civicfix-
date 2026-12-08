import React, { useState, useMemo, useEffect, useRef } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useApp } from '../../context/AppContext';
import { useTranslation } from '../../context/LanguageContext';
import { complaintService } from '../../services/complaintService';
import { apiClient } from '../../services/apiClient';
import { CATEGORIES } from '../../constants/statusConstants';
import { Breadcrumb } from '../../components/common/Breadcrumb';
import { ImageUploadManager } from '../../components/common/ImageUploadManager';
import { TamilNaduLocationPicker } from '../../components/common/TamilNaduLocationPicker';
import { geolocationService } from '../../services/geolocationService';
import VoiceInputButton from '../../components/common/VoiceInputButton';
import { suggestCategoryFromText, analyzeComplaintText, mapBackendCategoryToFrontendId } from '../../utils/triageUtils';
import { CALIBRATION_MARKERS, computeCalibratedMeasurement, runCanvasAutoMeasurement } from '../../utils/defectMeasurement';
import SmartVisionPanel from '../../components/citizen/SmartVisionPanel';

export const ReportComplaintPage = () => {
  const navigate = useNavigate();
  const { currentUser, refreshComplaints, showToast } = useApp();
  const { t, language } = useTranslation();

  const [currentStep, setCurrentStep] = useState(1);
  const [formData, setFormData] = useState({
    title: '',
    categoryId: 'roads',
    otherCategoryDescription: '',
    description: '',
    priority: 'HIGH',
    address: '',
    ward: currentUser?.ward || '',
    landmark: '',
    coordinates: null,
    accuracyMeters: null,
    locationConfirmed: false,
    photos: [],
    visionConsent: false,
    calibrationReferenceType: 'NONE',
    customMarkerCm: '',
    markerPixelSpan: '',
    defectLengthPx: '',
    defectWidthPx: '',
    aiEstimatedLengthCm: null,
    aiEstimatedWidthCm: null,
    aiMeasurementConfidence: null,
    citizenConfirmedLengthCm: '',
    citizenConfirmedWidthCm: ''
  });

  const calibratedEstimate = useMemo(() => computeCalibratedMeasurement({
    markerType: formData.calibrationReferenceType,
    customMarkerCm: formData.customMarkerCm,
    markerPixelSpan: formData.markerPixelSpan,
    defectLengthPx: formData.defectLengthPx,
    defectWidthPx: formData.defectWidthPx
  }), [
    formData.calibrationReferenceType,
    formData.customMarkerCm,
    formData.markerPixelSpan,
    formData.defectLengthPx,
    formData.defectWidthPx
  ]);

  const [features, setFeatures] = useState({ visionEnabled: false, visionProviderName: null });
  const [autoMeasuring, setAutoMeasuring] = useState(false);
  const [autoMeasureNote, setAutoMeasureNote] = useState('');
  const [autoOverlay, setAutoOverlay] = useState(null);
  const [smartVisionAnalyzing, setSmartVisionAnalyzing] = useState(false);
  const [smartVisionResult, setSmartVisionResult] = useState(null);
  const [smartVisionError, setSmartVisionError] = useState('');

  useEffect(() => {
    let active = true;
    apiClient.features.getFeatures()
      .then((res) => {
        if (!active) return;
        const data = res?.data || res;
        if (data) {
          setFeatures({
            visionEnabled: Boolean(data.visionEnabled),
            visionProviderName: data.visionProviderName || null
          });
        }
      })
      .catch(() => {
        if (active) setFeatures({ visionEnabled: false, visionProviderName: null });
      });
    return () => { active = false; };
  }, []);

  const [submitting, setSubmitting] = useState(false);
  const submitInFlightRef = useRef(false);
  const [submittedComplaint, setSubmittedComplaint] = useState(null);
  const [errors, setErrors] = useState({});
  const [suggestionDismissed, setSuggestionDismissed] = useState(false);
  const [suggestionKept, setSuggestionKept] = useState(false);

  // Geolocation state
  const [geoLoading, setGeoLoading] = useState(false);
  const [geoError, setGeoError] = useState('');
  const [showGeoPrompt, setShowGeoPrompt] = useState(false);
  const [geoSuccessNote, setGeoSuccessNote] = useState('');

  // Handle location detection via navigator.geolocation
  const handleDetectLocation = async () => {
    setShowGeoPrompt(false);
    setGeoLoading(true);
    setGeoError('');
    setGeoSuccessNote('');

    try {
      const position = await geolocationService.getCurrentPosition();
      const { lat, lng, accuracyMeters } = position;

      // Reverse geocode to address
      const geoResult = await geolocationService.reverseGeocode(lat, lng);

      setFormData((prev) => ({
        ...prev,
        coordinates: { lat, lng },
        accuracyMeters: accuracyMeters || null,
        address: geoResult.streetAddress || `${lat.toFixed(5)}, ${lng.toFixed(5)}`,
        ward: geoResult.cityDistrict || prev.ward,
        locationConfirmed: true
      }));

      setGeoSuccessNote(
        `Device location locked (${accuracyMeters ? `±${accuracyMeters}m accuracy` : 'GPS active'}). Address resolved via OpenStreetMap.`
      );
      showToast('Detected your location and resolved address!', 'success');
    } catch (err) {
      console.warn('Geolocation detection failure:', err);
      setGeoError(err.message || 'Unable to retrieve device coordinates.');
      showToast('Location detection failed. You can enter your address manually.', 'warning');
    } finally {
      setGeoLoading(false);
    }
  };

  // Handle location update from Tamil Nadu map pin drag/click
  const handleMapLocationSelect = async (loc) => {
    setGeoError('');
    setGeoSuccessNote('');

    const newCoords = { lat: loc.lat, lng: loc.lng };
    setFormData((prev) => ({
      ...prev,
      coordinates: newCoords,
      accuracyMeters: null // reset device sensor accuracy since pin was manually positioned
    }));

    // Trigger reverse geocoding for new pin
    const geoResult = await geolocationService.reverseGeocode(loc.lat, loc.lng);
    if (geoResult.success && geoResult.streetAddress) {
      setFormData((prev) => ({
        ...prev,
        address: loc.address || geoResult.streetAddress,
        ward: geoResult.cityDistrict || prev.ward,
        locationConfirmed: true
      }));
    }
  };

  // Handle locating the user-typed address onto the interactive map
  const handleLocateAddressOnMap = async (customQuery) => {
    const query = typeof customQuery === 'string' ? customQuery : formData.address;
    if (!query || !query.trim()) return;
    setGeoLoading(true);
    setGeoError('');
    try {
      const loc = await geolocationService.searchLocation(query);
      if (loc && loc.lat && loc.lng) {
        setFormData((prev) => ({
          ...prev,
          coordinates: { lat: loc.lat, lng: loc.lng },
          address: loc.streetAddress || query,
          ward: loc.cityDistrict || prev.ward,
          accuracyMeters: null,
          locationConfirmed: true
        }));
        setGeoSuccessNote(`Pin & Coordinates updated: ${loc.lat.toFixed(5)}° N, ${loc.lng.toFixed(5)}° E (${loc.streetAddress || query})`);
        showToast(`Located "${loc.streetAddress || query}" on map!`, 'success');
      } else {
        showToast('Could not resolve address automatically. You can click or drag the pin on the map.', 'info');
      }
    } catch (err) {
      console.warn('Geocoding error:', err);
    } finally {
      setGeoLoading(false);
    }
  };

  const validateStep = (step) => {
    const newErrors = {};
    if (step === 1) {
      const trimmedTitle = formData.title.trim();
      if (!trimmedTitle) {
        newErrors.title = t('reportComplaint.validationTitleRequired');
      } else if (trimmedTitle.length < 5 || trimmedTitle.length > 200) {
        newErrors.title = t('reportComplaint.validationTitleLength');
      }

      const trimmedDesc = formData.description.trim();
      if (!trimmedDesc) {
        newErrors.description = t('reportComplaint.validationDescRequired');
      } else if (trimmedDesc.length < 10 || trimmedDesc.length > 2000) {
        newErrors.description = t('reportComplaint.validationDescLength');
      }
      if (formData.categoryId === 'others') {
        const trimmedOther = (formData.otherCategoryDescription || '').trim();
        if (!trimmedOther || trimmedOther.length < 5) {
          newErrors.otherCategoryDescription = t('reportComplaint.otherCategoryRequired') || 'Please specify the category or issue type (at least 5 characters).';
        }
      }
    }
    if (step === 3) {
      const trimmedAddress = formData.address.trim();
      if (!trimmedAddress) {
        newErrors.address = t('reportComplaint.validationAddressRequired');
      } else if (trimmedAddress.length < 3 || trimmedAddress.length > 255) {
        newErrors.address = t('reportComplaint.validationAddressLength');
      }
      if (!formData.locationConfirmed) {
        newErrors.locationConfirmed = t('reportComplaint.validationLocationConfirm');
      }
      if (formData.coordinates && (formData.coordinates.lat != null || formData.coordinates.lng != null)) {
        const lat = Number(formData.coordinates.lat);
        const lng = Number(formData.coordinates.lng);
        if (!Number.isFinite(lat) || lat < -90 || lat > 90 || !Number.isFinite(lng) || lng < -180 || lng > 180) {
          newErrors.address = t('reportComplaint.validationInvalidCoords');
        }
      }
    }
    setErrors(newErrors);
    return Object.keys(newErrors).length === 0;
  };

  const handleNextStep = () => {
    if (validateStep(currentStep)) {
      setCurrentStep((prev) => Math.min(prev + 1, 4));
    }
  };

  const handlePrevStep = () => {
    setCurrentStep((prev) => Math.max(prev - 1, 1));
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    if (submitInFlightRef.current || submitting) {
      return;
    }
    const isStep1Valid = validateStep(1);
    if (!isStep1Valid) {
      setCurrentStep(1);
      return;
    }
    const isStep3Valid = validateStep(3);
    if (!isStep3Valid) {
      setCurrentStep(3);
      return;
    }

    submitInFlightRef.current = true;
    setSubmitting(true);
    try {
      const selectedCat = CATEGORIES.find((c) => c.id === formData.categoryId) || CATEGORIES[0];
      const photoUrls = formData.photos.map((p) => p.url).filter(Boolean);

      const realFiles = formData.photos.filter((p) => p && p.file).map((p) => p.file);

      const created = await complaintService.create({
        title: formData.title,
        category: selectedCat.backendKey || selectedCat.name,
        categoryId: formData.categoryId,
        customCategoryDescription: formData.categoryId === 'others' ? formData.otherCategoryDescription.trim() : null,
        description: formData.description,
        priority: formData.priority,
        address: formData.address,
        ward: formData.ward,
        landmark: formData.landmark,
        coordinates: formData.coordinates,
        accuracyMeters: formData.accuracyMeters,
        photos: photoUrls,
        files: realFiles,
        visionConsent: Boolean(formData.visionConsent),
        calibrationReferenceType: formData.calibrationReferenceType !== 'NONE' ? formData.calibrationReferenceType : null,
        aiEstimatedLengthCm: calibratedEstimate.calibrated ? calibratedEstimate.estimatedLengthCm : null,
        aiEstimatedWidthCm: calibratedEstimate.calibrated ? calibratedEstimate.estimatedWidthCm : null,
        aiMeasurementConfidence: calibratedEstimate.calibrated ? calibratedEstimate.confidence : null,
        citizenConfirmedLengthCm: formData.citizenConfirmedLengthCm ? Number(formData.citizenConfirmedLengthCm) : null,
        citizenConfirmedWidthCm: formData.citizenConfirmedWidthCm ? Number(formData.citizenConfirmedWidthCm) : null,
        citizenId: currentUser?.id,
        citizenName: currentUser?.name,
        citizenEmail: currentUser?.email
      });

      await refreshComplaints();
      setSubmittedComplaint(created);
      showToast('Complaint submitted successfully and queued for review!', 'success');
    } catch (err) {
      console.error(err);
      if (err.validationErrors || err.data?.validationErrors) {
        const fieldErrors = err.validationErrors || err.data.validationErrors;
        setErrors(fieldErrors);
        if (fieldErrors.title || fieldErrors.description) {
          setCurrentStep(1);
        } else if (fieldErrors.address || fieldErrors.latitude || fieldErrors.longitude) {
          setCurrentStep(3);
        }
      }
      showToast(err.message || 'Submission failed. Please check form fields.', 'error');
    } finally {
      submitInFlightRef.current = false;
      setSubmitting(false);
    }
  };

  const [backendCategorySuggestion, setBackendCategorySuggestion] = useState(null);
  const [backendCategoryLoading, setBackendCategoryLoading] = useState(false);

  useEffect(() => {
    const text = (formData.title + ' ' + formData.description).trim();
    setSuggestionDismissed(false);
    setSuggestionKept(false);
    if (!text || text.length < 5) {
      setBackendCategorySuggestion(null);
      return;
    }

    let active = true;
    const timer = setTimeout(async () => {
      setBackendCategoryLoading(true);
      try {
        const res = await complaintService.suggestCategory(text, language || 'en');
        if (active && res) {
          const confident = Boolean(res.isConfident) && Boolean(res.category);
          const frontId = confident ? mapBackendCategoryToFrontendId(res.category) : null;
          setBackendCategorySuggestion({
            id: frontId,
            category: res.category || null,
            confidence: confident ? res.confidence : null,
            isConfident: confident,
            explanation: res.explanation || '',
            matchedTokens: Array.isArray(res.matchedTokens) ? res.matchedTokens : [],
            alternatives: Array.isArray(res.alternativeCategories)
              ? res.alternativeCategories.map((c) => mapBackendCategoryToFrontendId(c))
              : []
          });
        }
      } catch (err) {
        console.debug('Backend category suggestion fallback to local lexicon:', err);
      } finally {
        if (active) setBackendCategoryLoading(false);
      }
    }, 400);

    return () => {
      active = false;
      clearTimeout(timer);
    };
  }, [formData.title, formData.description, language]);

  const localTextAnalysis = useMemo(() => {
    return analyzeComplaintText(`${formData.title} ${formData.description}`.trim());
  }, [formData.title, formData.description]);

  const recommendationState = useMemo(() => {
    const combinedText = `${formData.title} ${formData.description}`.trim();
    if (combinedText.length < 3) {
      return { status: 'IDLE', categoryId: null, matchedKeywords: [], alternatives: [], confidence: null, explanation: '' };
    }
    if (backendCategorySuggestion && backendCategorySuggestion.isConfident && backendCategorySuggestion.id) {
      return {
        status: 'CONFIDENT',
        categoryId: backendCategorySuggestion.id,
        matchedKeywords: localTextAnalysis.matchedKeywords,
        alternatives: backendCategorySuggestion.alternatives,
        confidence: backendCategorySuggestion.confidence,
        explanation: backendCategorySuggestion.explanation
      };
    }
    if (localTextAnalysis.isConfident && localTextAnalysis.categoryId) {
      return {
        status: 'CONFIDENT',
        categoryId: localTextAnalysis.categoryId,
        matchedKeywords: localTextAnalysis.matchedKeywords,
        alternatives: localTextAnalysis.alternatives,
        confidence: null,
        explanation: ''
      };
    }
    if (localTextAnalysis.reasonCode === 'AMBIGUOUS' && localTextAnalysis.alternatives.length > 1) {
      return {
        status: 'AMBIGUOUS',
        categoryId: null,
        matchedKeywords: localTextAnalysis.matchedKeywords,
        alternatives: localTextAnalysis.alternatives,
        confidence: null,
        explanation: ''
      };
    }
    return {
      status: 'NO_MATCH',
      categoryId: null,
      matchedKeywords: [],
      alternatives: [],
      confidence: null,
      explanation: ''
    };
  }, [backendCategorySuggestion, localTextAnalysis, formData.title, formData.description]);

  const suggestedCategory = recommendationState.categoryId;

  const suggestedCategoryObj = useMemo(() => {
    return CATEGORIES.find((c) => c.id === suggestedCategory) || null;
  }, [suggestedCategory]);

  const [duplicateWarning, setDuplicateWarning] = useState(null);

  useEffect(() => {
    if (!formData.coordinates?.lat || !formData.coordinates?.lng) {
      setDuplicateWarning(null);
      return;
    }

    let active = true;
    const timer = setTimeout(async () => {
      try {
        const res = await apiClient.complaints.getPublicNearby({
          lat: formData.coordinates.lat,
          lng: formData.coordinates.lng,
          radiusKm: 0.1, // 100 meters
          limit: 5
        });
        const items = res?.data || res || [];
        if (active && Array.isArray(items) && items.length > 0) {
          const match = items.find((item) => {
            if (!item.referenceId) return false;
            const catMatches = !formData.categoryId ||
              (item.category && item.category.toLowerCase().includes(formData.categoryId.toLowerCase()));
            return catMatches;
          }) || items[0];

          if (match && match.referenceId) {
            setDuplicateWarning({
              referenceId: match.referenceId,
              category: match.category,
              distanceMeters: match.distanceMeters || 50
            });
          } else {
            setDuplicateWarning(null);
          }
        } else if (active) {
          setDuplicateWarning(null);
        }
      } catch (err) {
        if (active) setDuplicateWarning(null);
      }
    }, 500);

    return () => {
      active = false;
      clearTimeout(timer);
    };
  }, [formData.coordinates?.lat, formData.coordinates?.lng, formData.categoryId]);

  const selectedCategoryObj = CATEGORIES.find((c) => c.id === formData.categoryId) || CATEGORIES[0];

  return (
    <div className="w-full max-w-5xl mx-auto flex flex-col gap-6">
      <Breadcrumb
        items={[
          { label: 'Citizen Portal', path: '/citizen/dashboard', icon: 'home' },
          { label: 'Complaints', path: '/citizen/complaints' },
          { label: 'Report Defect' }
        ]}
      />

      {/* Confirmation State */}
      {submittedComplaint ? (
        <div className="bg-surface-container-lowest rounded-2xl p-8 border border-outline-variant/30 shadow-sm text-center max-w-2xl mx-auto space-y-6 animate-fade-in">
          <div className="w-16 h-16 rounded-full bg-emerald-100 text-emerald-700 flex items-center justify-center mx-auto shadow-sm">
            <span className="material-symbols-outlined text-[36px]">verified</span>
          </div>

          <div className="space-y-2">
            <div className="flex flex-wrap items-center justify-center gap-2">
              <span className="font-code text-xs font-bold text-primary-container px-3 py-1 rounded-full bg-surface-container">
                TICKET #{submittedComplaint.referenceId || submittedComplaint.id}
              </span>
              {submittedComplaint.isLiveBackend ? (
                <span className="inline-flex items-center gap-1 text-[11px] font-semibold text-emerald-800 bg-emerald-50 px-2.5 py-0.5 rounded-full border border-emerald-200">
                  <span className="material-symbols-outlined text-[13px]">cloud_done</span>
                  PostgreSQL Verified
                </span>
              ) : (
                <span className="inline-flex items-center gap-1 text-[11px] font-semibold text-amber-800 bg-amber-50 px-2.5 py-0.5 rounded-full border border-amber-200">
                  <span className="material-symbols-outlined text-[13px]">info</span>
                  Offline Demo Mode
                </span>
              )}
            </div>
            <h2 className="font-headline-sm text-2xl font-bold text-on-surface">
              {t('reportComplaint.successTitle')}
            </h2>
            <p className="text-body-sm text-on-surface-variant max-w-md mx-auto">
              {t('reportComplaint.successMessage')}
            </p>
          </div>

          <div className="bg-surface-container-low p-4 rounded-xl text-left text-xs space-y-2 border border-outline-variant/30">
            <div className="flex justify-between py-1 border-b border-outline-variant/30">
              <span className="text-tertiary">{t('common.category')}</span>
              <span className="font-semibold text-on-surface">{t(`categories.${submittedComplaint.categoryId}`) || submittedComplaint.category}</span>
            </div>
            <div className="flex justify-between py-1 border-b border-outline-variant/30">
              <span className="text-tertiary">{t('reportComplaint.locationPinningTitle')}</span>
              <span className="font-semibold text-on-surface text-right max-w-xs truncate">
                {submittedComplaint.location?.address}
              </span>
            </div>
            <div className="flex justify-between py-1 border-b border-outline-variant/30">
              <span className="text-tertiary">{t('reportComplaint.gpsCoordsLabel')}</span>
              <span className="font-code text-on-surface">
                {submittedComplaint.location?.coordinates?.lat.toFixed(5)}° N,{' '}
                {submittedComplaint.location?.coordinates?.lng.toFixed(5)}° E
              </span>
            </div>
            <div className="flex justify-between py-1">
              <span className="text-tertiary">{t('common.status')}</span>
              <span className="px-2 py-0.5 rounded-full bg-surface-container font-semibold text-primary-container">
                {t(`status.${submittedComplaint.status}`) || submittedComplaint.status}
              </span>
            </div>
          </div>

          <div className="flex flex-col sm:flex-row items-center justify-center gap-3 pt-2">
            <Link
              to={`/citizen/complaints/${submittedComplaint.id}`}
              className="w-full sm:w-auto px-6 py-2.5 bg-primary-container hover:bg-primary text-white text-xs font-semibold rounded-xl shadow-sm transition-all flex items-center justify-center gap-2"
            >
              <span className="material-symbols-outlined text-[18px]">track_changes</span>
              <span>{t('reportComplaint.viewComplaintButton')}</span>
            </Link>
            <button
              type="button"
              onClick={() => {
                setSubmittedComplaint(null);
                setCurrentStep(1);
                setFormData({
                  title: '',
                  categoryId: 'roads',
                  description: '',
                  priority: 'HIGH',
                  address: '',
                  ward: currentUser?.ward || '',
                  landmark: '',
                  coordinates: null,
                  accuracyMeters: null,
                  locationConfirmed: false,
                  photos: [],
                  visionConsent: false
                });
              }}
              className="w-full sm:w-auto px-5 py-2.5 bg-surface-container hover:bg-surface-container-high text-on-surface text-xs font-semibold rounded-xl transition-all"
            >
              {t('reportComplaint.reportAnotherButton')}
            </button>
          </div>
        </div>
      ) : (
        <form onSubmit={handleSubmit} className="space-y-6">
          {/* Header */}
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
            <div>
              <h1 className="font-headline-sm text-2xl font-bold text-on-surface">
                {t('reportComplaint.pageTitle')}
              </h1>
              <p className="text-body-sm text-on-surface-variant">
                {t('reportComplaint.subtitle')}
              </p>
            </div>
          </div>

          {/* Stepper Navigation */}
          {(() => {
            const steps = [
              { num: 1, label: t('reportComplaint.step1Title') },
              { num: 2, label: t('reportComplaint.step2Title') },
              { num: 3, label: t('reportComplaint.step3Title') },
              { num: 4, label: t('reportComplaint.step4Title') }
            ];
            const activeStepObj = steps.find((s) => s.num === currentStep) || steps[0];
            return (
              <div className="bg-surface-container-lowest rounded-2xl p-3 sm:p-4 shadow-sm border border-outline-variant/30 space-y-3">
                <div className="flex items-center justify-between gap-2 text-xs">
                  <span className="font-bold text-primary-container">
                    Step {currentStep} of 4: <span className="text-on-surface">{activeStepObj.label}</span>
                  </span>
                  <span className="font-mono text-[11px] text-tertiary shrink-0">{currentStep * 25}%</span>
                </div>
                <div className="w-full h-1.5 bg-surface-container rounded-full overflow-hidden">
                  <div
                    className="h-full bg-primary-container transition-all duration-300 rounded-full"
                    style={{ width: `${currentStep * 25}%` }}
                  />
                </div>
                <div className="grid grid-cols-2 lg:grid-cols-4 gap-2">
                  {steps.map((s) => {
                    const isActive = currentStep === s.num;
                    const isPassed = currentStep > s.num;
                    return (
                      <button
                        key={s.num}
                        type="button"
                        aria-current={isActive ? 'step' : undefined}
                        onClick={() => {
                          if (s.num < currentStep || validateStep(currentStep)) {
                            setCurrentStep(s.num);
                          }
                        }}
                        className={`flex items-center gap-2 p-2 rounded-xl text-left transition-all min-w-0 ${
                          isActive
                            ? 'bg-primary/10 border border-primary-container/50 shadow-xs'
                            : isPassed
                            ? 'bg-emerald-50/70 border border-emerald-200/70 text-emerald-900'
                            : 'bg-surface-container-low/60 border border-outline-variant/20 opacity-80'
                        }`}
                      >
                        <div
                          className={`w-6 h-6 sm:w-7 sm:h-7 rounded-full flex items-center justify-center text-xs font-bold shrink-0 ${
                            isActive
                              ? 'bg-primary-container text-white shadow-sm'
                              : isPassed
                              ? 'bg-emerald-600 text-white'
                              : 'bg-surface-container text-tertiary'
                          }`}
                        >
                          {isPassed ? (
                            <span className="material-symbols-outlined text-[14px]">check</span>
                          ) : (
                            s.num
                          )}
                        </div>
                        <div className="min-w-0 flex-1">
                          <p className="text-[10px] uppercase font-bold text-tertiary leading-tight">Step {s.num}</p>
                          <p className="text-[11px] sm:text-xs font-semibold text-on-surface leading-snug line-clamp-2">{s.label}</p>
                        </div>
                      </button>
                    );
                  })}
                </div>
              </div>
            );
          })()}

          {/* Form Workspace Grid: Left Form (7 cols) + Right Rule Live Triage (5 cols) */}
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
            {/* Main Form (7 cols) */}
            <div className="lg:col-span-7 bg-surface-container-lowest rounded-2xl p-4 sm:p-6 shadow-sm border border-outline-variant/30 space-y-6">
              {/* STEP 1: Details */}
              {currentStep === 1 && (
                <div className="space-y-5 animate-fade-in">
                  <h2 className="font-title text-base font-bold text-on-surface">{t('reportComplaint.step1Heading')}</h2>

                  {/* Title */}
                  <div className="space-y-1">
                    <label className="block text-xs font-semibold text-on-surface" htmlFor="complaint-title">
                      {t('reportComplaint.issueTitleLabel')}
                    </label>
                    <input
                      id="complaint-title"
                      type="text"
                      required
                      placeholder={t('reportComplaint.issueTitlePlaceholder')}
                      value={formData.title}
                      onChange={(e) => setFormData({ ...formData, title: e.target.value })}
                      className="w-full px-3.5 py-2.5 bg-surface-container-low rounded-xl text-sm text-on-surface placeholder:text-outline border border-transparent focus:border-primary-container focus:bg-surface-container-lowest focus:outline-none transition-all"
                    />
                    {errors.title && <p role="alert" className="text-xs text-error">{errors.title}</p>}
                  </div>

                  {/* Category Selector */}
                  <div className="space-y-2">
                    <div className="flex items-center justify-between">
                      <label className="block text-xs font-semibold text-on-surface">
                        {t('reportComplaint.categoryLabel')}
                      </label>
                    </div>

                    {/* Rule / Lexicon Live Suggestion Panel */}
                    {!suggestionDismissed && !suggestionKept && recommendationState.status === 'CONFIDENT' && suggestedCategoryObj && suggestedCategoryObj.id !== formData.categoryId && (
                      <div
                        data-testid="suggested-category-banner"
                        className="p-3 rounded-xl bg-primary/10 border border-primary/25 text-xs text-on-surface space-y-2 animate-fade-in"
                      >
                        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2">
                          <div className="flex items-center gap-2 text-primary-container">
                            <span className="material-symbols-outlined text-[18px]">auto_fix_high</span>
                            <span>
                              {t('reportComplaint.suggestionMatchTitle')}{' '}
                              <strong className="underline">{t(`categories.${suggestedCategoryObj.id}`) || suggestedCategoryObj.name}</strong>
                            </span>
                          </div>
                          {recommendationState.confidence != null && (
                            <span className="text-[11px] font-mono px-2 py-0.5 rounded bg-surface-container-lowest text-primary-container border border-primary/20 self-start">
                              {t('reportComplaint.suggestionHeuristicScore', { score: Math.round(recommendationState.confidence) })}
                            </span>
                          )}
                        </div>

                        {(recommendationState.explanation || recommendationState.matchedKeywords.length > 0) && (
                          <div className="text-[11px] text-on-surface-variant space-y-1">
                            {recommendationState.explanation && <p>{recommendationState.explanation}</p>}
                            {recommendationState.matchedKeywords.length > 0 && (
                              <div className="flex flex-wrap items-center gap-1.5">
                                <span className="font-semibold text-on-surface">{t('reportComplaint.suggestionKeywordsLabel')}</span>
                                {recommendationState.matchedKeywords.map((kw) => (
                                  <span key={kw} className="px-1.5 py-0.5 rounded bg-surface-container-lowest border border-outline-variant/40 font-mono text-[10px] text-on-surface">
                                    {kw}
                                  </span>
                                ))}
                              </div>
                            )}
                          </div>
                        )}

                        <div className="flex flex-wrap items-center gap-2 pt-1">
                          <button
                            type="button"
                            onClick={() => setFormData((prev) => ({ ...prev, categoryId: suggestedCategoryObj.id }))}
                            className="px-2.5 py-1 rounded-lg bg-primary-container text-white font-semibold text-[11px] hover:bg-primary transition-all shadow-xs"
                          >
                            {t('reportComplaint.applySuggestion')}
                          </button>
                          <button
                            type="button"
                            onClick={() => setSuggestionKept(true)}
                            className="px-2.5 py-1 rounded-lg border border-outline-variant/50 bg-surface-container-lowest text-on-surface font-semibold text-[11px] hover:bg-surface-container transition-all"
                          >
                            {t('reportComplaint.suggestionKeepMySelection')}
                          </button>
                          <button
                            type="button"
                            onClick={() => setSuggestionDismissed(true)}
                            className="px-2 py-1 rounded-lg text-tertiary hover:text-on-surface font-medium text-[11px] transition-all"
                          >
                            {t('reportComplaint.suggestionDismiss')}
                          </button>
                        </div>
                      </div>
                    )}

                    {!suggestionDismissed && recommendationState.status === 'AMBIGUOUS' && (
                      <div
                        data-testid="ambiguous-category-banner"
                        className="p-3 rounded-xl bg-amber-50/90 border border-amber-200 text-xs text-amber-950 space-y-2 animate-fade-in"
                      >
                        <div className="flex items-center justify-between gap-2">
                          <span className="font-semibold flex items-center gap-1.5">
                            <span className="material-symbols-outlined text-[16px] text-amber-700">help</span>
                            <span>{t('reportComplaint.suggestionAmbiguousTitle')}</span>
                          </span>
                          <button
                            type="button"
                            onClick={() => setSuggestionDismissed(true)}
                            className="text-[11px] text-amber-800 hover:underline"
                          >
                            {t('reportComplaint.suggestionDismiss')}
                          </button>
                        </div>
                        <p className="text-[11px] text-amber-900">{t('reportComplaint.suggestionAmbiguousDesc')}</p>
                        <div className="flex flex-wrap gap-1.5">
                          {recommendationState.alternatives.map((altId) => {
                            const altCat = CATEGORIES.find((c) => c.id === altId);
                            if (!altCat) return null;
                            return (
                              <button
                                key={altId}
                                type="button"
                                onClick={() => setFormData((prev) => ({ ...prev, categoryId: altId }))}
                                className="px-2.5 py-1 rounded-lg bg-white border border-amber-300 text-amber-950 font-semibold text-[11px] hover:bg-amber-100 transition-colors"
                              >
                                {t(`categories.${altCat.id}`) || altCat.name}
                              </button>
                            );
                          })}
                        </div>
                      </div>
                    )}

                    {!suggestionDismissed && recommendationState.status === 'NO_MATCH' && (
                      <div
                        data-testid="no-match-category-banner"
                        className="p-2.5 rounded-xl bg-surface-container-low border border-outline-variant/40 text-xs text-on-surface-variant flex items-center justify-between gap-2"
                      >
                        <div className="flex items-center gap-2">
                          <span className="material-symbols-outlined text-[16px] text-tertiary">category</span>
                          <div>
                            <span className="font-semibold text-on-surface block">{t('reportComplaint.suggestionNoMatchTitle')}</span>
                            <span className="text-[11px]">{t('reportComplaint.suggestionNoMatchDesc')}</span>
                          </div>
                        </div>
                        <button
                          type="button"
                          onClick={() => setSuggestionDismissed(true)}
                          className="text-[11px] text-tertiary hover:text-on-surface shrink-0"
                        >
                          {t('reportComplaint.suggestionDismiss')}
                        </button>
                      </div>
                    )}

                    <div className="grid grid-cols-2 sm:grid-cols-3 gap-2.5">
                      {CATEGORIES.map((cat) => {
                        const isSelected = formData.categoryId === cat.id;
                        return (
                          <button
                            key={cat.id}
                            type="button"
                            aria-pressed={isSelected}
                            onClick={() => setFormData({ ...formData, categoryId: cat.id })}
                            className={`p-3 rounded-xl border text-left transition-all flex flex-col justify-between gap-2 min-h-[76px] ${
                              isSelected
                                ? 'border-primary-container bg-surface-container-low text-primary-container shadow-sm ring-1 ring-primary-container'
                                : 'border-outline-variant/40 bg-surface-container-lowest hover:bg-surface-container-low/40 text-on-surface'
                            }`}
                          >
                            <div className="flex items-center justify-between w-full">
                              <span className="material-symbols-outlined text-[20px]">{cat.icon}</span>
                              {isSelected && (
                                <span className="material-symbols-outlined text-[16px] text-primary-container">check_circle</span>
                              )}
                            </div>
                            <span className="text-xs font-semibold leading-tight">
                              {t(`categories.${cat.id}`) || cat.name}
                            </span>
                          </button>
                        );
                      })}
                    </div>

                    {formData.categoryId === 'others' && (
                      <div className="pt-2 space-y-1.5 animate-fade-in">
                        <label className="block text-xs font-semibold text-on-surface" htmlFor="other-category-desc">
                          {t('reportComplaint.otherCategoryLabel') || 'Specify Issue Category'} *
                        </label>
                        <input
                          id="other-category-desc"
                          type="text"
                          maxLength={200}
                          required
                          placeholder={t('reportComplaint.otherCategoryPlaceholder') || 'e.g. Open manhole cover, stray cattle hazard, damaged bus shelter...'}
                          value={formData.otherCategoryDescription}
                          onChange={(e) => setFormData({ ...formData, otherCategoryDescription: e.target.value })}
                          className="w-full px-3.5 py-2.5 bg-surface-container-low rounded-xl text-sm text-on-surface placeholder:text-outline border border-primary-container/40 focus:border-primary-container focus:bg-surface-container-lowest focus:outline-none transition-all"
                        />
                        {errors.otherCategoryDescription && (
                          <p className="text-xs text-error">{errors.otherCategoryDescription}</p>
                        )}
                      </div>
                    )}
                  </div>

                  {/* Description & Web Speech API Voice Input */}
                  <div className="space-y-1.5">
                    <div className="flex items-center justify-between gap-2">
                      <label className="block text-xs font-semibold text-on-surface" htmlFor="complaint-desc">
                        {t('reportComplaint.narrativeLabel')}
                      </label>
                      <VoiceInputButton
                        onTranscript={(spokenText) => {
                          setFormData((prev) => ({
                            ...prev,
                            description: prev.description ? `${prev.description} ${spokenText}` : spokenText
                          }));
                        }}
                      />
                    </div>
                    <textarea
                      id="complaint-desc"
                      rows={4}
                      required
                      placeholder={t('reportComplaint.narrativePlaceholder')}
                      value={formData.description}
                      onChange={(e) => setFormData({ ...formData, description: e.target.value })}
                      className="w-full px-3.5 py-2.5 bg-surface-container-low rounded-xl text-sm text-on-surface placeholder:text-outline border border-transparent focus:border-primary-container focus:bg-surface-container-lowest focus:outline-none transition-all"
                    />
                    {errors.description && <p className="text-xs text-error">{errors.description}</p>}
                  </div>

                  {/* Priority */}
                  <div className="space-y-1.5">
                    <label htmlFor="complaint-priority" className="block text-xs font-semibold text-on-surface">
                      {t('reportComplaint.priorityLabel')}
                    </label>
                    <select
                      id="complaint-priority"
                      value={formData.priority}
                      onChange={(e) => setFormData({ ...formData, priority: e.target.value })}
                      className="w-full px-3.5 py-2.5 bg-surface-container-low rounded-xl text-sm text-on-surface border border-transparent focus:border-primary-container focus:bg-surface-container-lowest focus:outline-none transition-all"
                    >
                      <option value="CRITICAL">{t('reportComplaint.priorityCritical')}</option>
                      <option value="HIGH">{t('reportComplaint.priorityHigh')}</option>
                      <option value="MEDIUM">{t('reportComplaint.priorityMedium')}</option>
                      <option value="LOW">{t('reportComplaint.priorityLow')}</option>
                    </select>
                    <p className="text-[11px] text-on-surface-variant">
                      {formData.priority === 'CRITICAL' && t('reportComplaint.priorityHintCritical')}
                      {formData.priority === 'HIGH' && t('reportComplaint.priorityHintHigh')}
                      {formData.priority === 'MEDIUM' && t('reportComplaint.priorityHintMedium')}
                      {formData.priority === 'LOW' && t('reportComplaint.priorityHintLow')}
                    </p>
                  </div>
                </div>
              )}

              {/* STEP 2: Real Photographs and Camera Capture */}
              {currentStep === 2 && (
                <div className="space-y-5 animate-fade-in">
                  <h2 className="font-title text-base font-bold text-on-surface">
                    {t('reportComplaint.step2Heading')}
                  </h2>

                  <ImageUploadManager
                    photos={formData.photos}
                    onChange={(newPhotos) => {
                      const prevFirstId = formData.photos[0]?.id || formData.photos[0]?.url;
                      const nextFirstId = newPhotos[0]?.id || newPhotos[0]?.url;
                      const primaryChanged = prevFirstId !== nextFirstId;
                      setFormData((prev) => ({
                        ...prev,
                        photos: newPhotos,
                        ...(primaryChanged
                          ? {
                              calibrationReferenceType: 'NONE',
                              customMarkerCm: '',
                              markerPixelSpan: '',
                              defectLengthPx: '',
                              defectWidthPx: '',
                              aiEstimatedLengthCm: '',
                              aiEstimatedWidthCm: ''
                            }
                          : {})
                      }));
                      if (primaryChanged) {
                        setAutoOverlay(null);
                        setAutoMeasureNote('');
                        setSmartVisionResult(null);
                        setSmartVisionError('');
                      }
                    }}
                    maxPhotos={5}
                    allowSampleDemo={false}
                    label={t('reportComplaint.photosLabel')}
                    helperText={t('reportComplaint.photosHelper')}
                  />

                  {/* Calibration-Assisted Defect Measurement (Optional, Separates Pixel vs Physical Scale) */}
                  <div className="p-4 rounded-xl bg-surface-container-low border border-outline-variant/30 space-y-3" data-testid="defect-measurement-panel">
                    <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2">
                      <div>
                        <h4 className="text-xs font-bold text-on-surface uppercase tracking-wider">
                          {t('reportComplaint.measurementTitle')}
                        </h4>
                        <p className="text-[11px] text-on-surface-variant mt-0.5">
                          {t('reportComplaint.measurementSubtitle')}
                        </p>
                      </div>
                      <span className="text-[10px] font-mono px-2 py-0.5 rounded bg-surface-container text-tertiary shrink-0">
                        {calibratedEstimate.calibrated ? t('reportComplaint.measurementStatusCalibrated') : t('reportComplaint.measurementStatusUncalibrated')}
                      </span>
                    </div>

                    {formData.photos.length > 0 && (
                      <div className="flex flex-wrap items-center gap-2">
                        <button
                          type="button"
                          disabled={autoMeasuring}
                          onClick={async () => {
                            const firstPhoto = formData.photos[0];
                            if (!firstPhoto?.url) return;
                            setAutoMeasuring(true);
                            setAutoMeasureNote('');
                            try {
                              const targetMarker = formData.calibrationReferenceType || 'NONE';
                              const res = await runCanvasAutoMeasurement(
                                firstPhoto.url,
                                targetMarker,
                                formData.customMarkerCm
                              );
                              setAutoOverlay({
                                imageUrl: firstPhoto.url,
                                analysisWidth: res.analysisWidth,
                                analysisHeight: res.analysisHeight,
                                markerBox: res.markerBox,
                                defectBox: res.defectBox
                              });
                              if (res.calibrated) {
                                setFormData((prev) => ({
                                  ...prev,
                                  calibrationReferenceType: targetMarker,
                                  markerPixelSpan: String(res.markerPixelSpan),
                                  defectLengthPx: String(res.defectLengthPx),
                                  defectWidthPx: String(res.defectWidthPx)
                                }));
                                setAutoMeasureNote(`Auto-detected reference & defect (${res.method}). Review and confirm below.`);
                              } else {
                                setAutoMeasureNote(res.limitationNote);
                              }
                            } catch {
                              setAutoMeasureNote('Could not auto-scan image pixels. You may enter manual measurements below.');
                            } finally {
                              setAutoMeasuring(false);
                            }
                          }}
                          className="px-3 py-1.5 rounded-lg bg-primary-container hover:bg-primary text-white text-xs font-semibold transition-colors flex items-center gap-1.5 disabled:opacity-60"
                        >
                          <span className="material-symbols-outlined text-[15px]">straighten</span>
                          <span>{autoMeasuring ? t('reportComplaint.measurementAutoScanning') : t('reportComplaint.measurementAutoBtn')}</span>
                        </button>
                        {autoMeasureNote && (
                          <span className="text-[11px] text-on-surface-variant">{autoMeasureNote}</span>
                        )}
                      </div>
                    )}

                    {autoOverlay && (autoOverlay.markerBox || autoOverlay.defectBox) && (
                      <div className="space-y-1.5" data-testid="measurement-overlay-preview">
                        <div className="relative inline-block max-w-full rounded-xl overflow-hidden border border-outline-variant/40 bg-black/5">
                          <img
                            src={autoOverlay.imageUrl}
                            alt="Uploaded defect with detected calibration and boundary overlay"
                            className="max-h-64 w-auto object-contain block"
                          />
                          <svg
                            viewBox={`0 0 ${autoOverlay.analysisWidth || 100} ${autoOverlay.analysisHeight || 100}`}
                            preserveAspectRatio="none"
                            className="absolute inset-0 w-full h-full pointer-events-none"
                          >
                            {autoOverlay.markerBox && (
                              <rect
                                x={autoOverlay.markerBox.x}
                                y={autoOverlay.markerBox.y}
                                width={autoOverlay.markerBox.width}
                                height={autoOverlay.markerBox.height}
                                fill="rgba(37, 99, 235, 0.12)"
                                stroke="#2563eb"
                                strokeWidth="2"
                                strokeDasharray="4 2"
                              />
                            )}
                            {autoOverlay.defectBox && (
                              <rect
                                x={autoOverlay.defectBox.x}
                                y={autoOverlay.defectBox.y}
                                width={autoOverlay.defectBox.width}
                                height={autoOverlay.defectBox.height}
                                fill="rgba(16, 185, 129, 0.14)"
                                stroke="#10b981"
                                strokeWidth="2"
                              />
                            )}
                          </svg>
                        </div>
                        <div className="flex flex-wrap items-center gap-3 text-[11px]">
                          {autoOverlay.markerBox && (
                            <span className="inline-flex items-center gap-1 text-blue-700 font-semibold">
                              <span className="w-2.5 h-2.5 inline-block border-2 border-blue-600 border-dashed" />
                              Reference Marker ({autoOverlay.markerBox.width}&times;{autoOverlay.markerBox.height} px)
                            </span>
                          )}
                          {autoOverlay.defectBox && (
                            <span className="inline-flex items-center gap-1 text-emerald-700 font-semibold">
                              <span className="w-2.5 h-2.5 inline-block border-2 border-emerald-600" />
                              Defect Boundary ({autoOverlay.defectBox.width}&times;{autoOverlay.defectBox.height} px)
                            </span>
                          )}
                        </div>
                      </div>
                    )}

                    <div className="pt-2 border-t border-outline-variant/20 space-y-2">
                      <h5 className="text-[11px] font-bold text-on-surface uppercase tracking-wider">
                        {t('reportComplaint.measurementPhysicalGroupTitle')}
                      </h5>
                      <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs">
                        <div className="space-y-1">
                          <label className="block font-semibold text-on-surface" htmlFor="calibration-marker-select">
                            {t('reportComplaint.measurementMarkerSelectLabel')}
                          </label>
                          <select
                            id="calibration-marker-select"
                            value={formData.calibrationReferenceType}
                            onChange={(e) => {
                              const nextMarker = e.target.value;
                              setFormData((prev) => ({
                                ...prev,
                                calibrationReferenceType: nextMarker,
                                ...(nextMarker === 'NONE'
                                  ? {
                                      customMarkerCm: '',
                                      markerPixelSpan: '',
                                      aiEstimatedLengthCm: '',
                                      aiEstimatedWidthCm: ''
                                    }
                                  : {})
                              }));
                              if (nextMarker === 'NONE') {
                                setAutoMeasureNote('');
                              }
                            }}
                            className="w-full px-3 py-2 bg-surface-container-lowest rounded-lg border border-outline-variant/40 text-xs text-on-surface"
                          >
                            {CALIBRATION_MARKERS.map((m) => (
                              <option key={m.id} value={m.id}>{m.label}</option>
                            ))}
                          </select>
                        </div>

                        {formData.calibrationReferenceType === 'CUSTOM_MARKER' && (
                          <div className="space-y-1">
                            <label className="block font-semibold text-on-surface" htmlFor="custom-marker-cm">
                              {t('reportComplaint.measurementCustomSizeLabel')}
                            </label>
                            <input
                              id="custom-marker-cm"
                              type="number"
                              min="1"
                              step="0.1"
                              placeholder="e.g. 30.0"
                              value={formData.customMarkerCm}
                              onChange={(e) => setFormData((prev) => ({ ...prev, customMarkerCm: e.target.value }))}
                              className="w-full px-3 py-2 bg-surface-container-lowest rounded-lg border border-outline-variant/40 text-xs text-on-surface"
                            />
                          </div>
                        )}
                      </div>
                    </div>

                    {formData.calibrationReferenceType !== 'NONE' && (
                      <div className="pt-2 border-t border-outline-variant/20 space-y-2">
                        <h5 className="text-[11px] font-bold text-on-surface uppercase tracking-wider">
                          {t('reportComplaint.measurementPixelGroupTitle')}
                        </h5>
                        <div className="grid grid-cols-1 sm:grid-cols-3 gap-2.5 text-xs">
                          <div className="space-y-1">
                            <label className="block text-[11px] font-semibold text-on-surface-variant" htmlFor="marker-px">
                              {t('reportComplaint.measurementMarkerPxLabel')}
                            </label>
                            <input
                              id="marker-px"
                              type="number"
                              min="10"
                              placeholder="e.g. 120"
                              value={formData.markerPixelSpan}
                              onChange={(e) => setFormData((prev) => ({ ...prev, markerPixelSpan: e.target.value }))}
                              className="w-full px-3 py-1.5 bg-surface-container-lowest rounded-lg border border-outline-variant/40 text-xs text-on-surface"
                            />
                          </div>
                          <div className="space-y-1">
                            <label className="block text-[11px] font-semibold text-on-surface-variant" htmlFor="defect-len-px">
                              {t('reportComplaint.measurementDefectLenPxLabel')}
                            </label>
                            <input
                              id="defect-len-px"
                              type="number"
                              min="1"
                              placeholder="e.g. 240"
                              value={formData.defectLengthPx}
                              onChange={(e) => setFormData((prev) => ({ ...prev, defectLengthPx: e.target.value }))}
                              className="w-full px-3 py-1.5 bg-surface-container-lowest rounded-lg border border-outline-variant/40 text-xs text-on-surface"
                            />
                          </div>
                          <div className="space-y-1">
                            <label className="block text-[11px] font-semibold text-on-surface-variant" htmlFor="defect-wid-px">
                              {t('reportComplaint.measurementDefectWidPxLabel')}
                            </label>
                            <input
                              id="defect-wid-px"
                              type="number"
                              min="1"
                              placeholder="e.g. 160"
                              value={formData.defectWidthPx}
                              onChange={(e) => setFormData((prev) => ({ ...prev, defectWidthPx: e.target.value }))}
                              className="w-full px-3 py-1.5 bg-surface-container-lowest rounded-lg border border-outline-variant/40 text-xs text-on-surface"
                            />
                          </div>
                        </div>
                      </div>
                    )}

                    {calibratedEstimate.calibrated ? (
                      <div className="p-3 rounded-lg bg-emerald-50 border border-emerald-200 text-xs space-y-2">
                        <div className="flex flex-wrap items-center justify-between gap-2">
                          <span className="font-bold text-emerald-900">
                            {calibratedEstimate.estimatedLengthCm} cm &times; {calibratedEstimate.estimatedWidthCm} cm (~{calibratedEstimate.estimatedAreaSqm} m&sup2;)
                          </span>
                          <span className="font-mono text-[11px] text-emerald-800">
                            {t('reportComplaint.measurementCalibratedScaleLabel', {
                              scale: (calibratedEstimate.knownMarkerCm / Number(formData.markerPixelSpan || 1)).toFixed(3)
                            })}
                          </span>
                        </div>
                        <p className="text-[11px] text-emerald-800">
                          {t('reportComplaint.measurementKnownSizeLabel', { cm: calibratedEstimate.knownMarkerCm })} &middot; {calibratedEstimate.limitationNote}
                        </p>
                        <div className="flex flex-wrap items-center gap-2">
                          <button
                            type="button"
                            onClick={() => setFormData((prev) => ({
                              ...prev,
                              citizenConfirmedLengthCm: String(calibratedEstimate.estimatedLengthCm),
                              citizenConfirmedWidthCm: String(calibratedEstimate.estimatedWidthCm)
                            }))}
                            className="px-3 py-1.5 rounded-lg bg-emerald-700 hover:bg-emerald-800 text-white text-xs font-semibold transition-colors"
                          >
                            {t('reportComplaint.measurementApplyBtn')}
                          </button>
                          <button
                            type="button"
                            onClick={() => setFormData((prev) => ({
                              ...prev,
                              calibrationReferenceType: 'NONE',
                              markerPixelSpan: '',
                              defectLengthPx: '',
                              defectWidthPx: ''
                            }))}
                            className="px-3 py-1.5 rounded-lg border border-emerald-300 bg-white hover:bg-emerald-100 text-emerald-900 text-xs font-semibold transition-colors"
                          >
                            {t('reportComplaint.measurementRejectBtn')}
                          </button>
                        </div>
                      </div>
                    ) : (
                      <p className="text-[11px] text-amber-800 bg-amber-50 border border-amber-200 rounded-lg px-3 py-2">
                        {calibratedEstimate.limitationNote}
                      </p>
                    )}

                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 pt-1 border-t border-outline-variant/20 text-xs">
                      <div className="space-y-1">
                        <label className="block text-[11px] font-semibold text-on-surface" htmlFor="confirmed-len-cm">
                          {t('reportComplaint.measurementConfirmedLenLabel')}
                        </label>
                        <input
                          id="confirmed-len-cm"
                          type="number"
                          min="0"
                          step="0.1"
                          placeholder="cm"
                          value={formData.citizenConfirmedLengthCm}
                          onChange={(e) => setFormData((prev) => ({ ...prev, citizenConfirmedLengthCm: e.target.value }))}
                          className="w-full px-3 py-1.5 bg-surface-container-lowest rounded-lg border border-outline-variant/40 text-xs text-on-surface"
                        />
                      </div>
                      <div className="space-y-1">
                        <label className="block text-[11px] font-semibold text-on-surface" htmlFor="confirmed-wid-cm">
                          {t('reportComplaint.measurementConfirmedWidLabel')}
                        </label>
                        <input
                          id="confirmed-wid-cm"
                          type="number"
                          min="0"
                          step="0.1"
                          placeholder="cm"
                          value={formData.citizenConfirmedWidthCm}
                          onChange={(e) => setFormData((prev) => ({ ...prev, citizenConfirmedWidthCm: e.target.value }))}
                          className="w-full px-3 py-1.5 bg-surface-container-lowest rounded-lg border border-outline-variant/40 text-xs text-on-surface"
                        />
                      </div>
                    </div>
                    <p className="text-[11px] text-tertiary">
                      {t('reportComplaint.measurementNotVerifiedNotice')}
                    </p>
                  </div>

                  {/* CivicFix Smart Vision Analysis (Local YOLO11n + Optional Consented External Gemini) */}
                  {formData.photos.length > 0 && (
                    <SmartVisionPanel
                      photoPreviewUrl={formData.photos[0]?.url}
                      photoName={formData.photos[0]?.name}
                      visionEnabled={features.visionEnabled}
                      visionProviderName={features.visionProviderName}
                      externalConsent={formData.visionConsent}
                      onToggleExternalConsent={(checked) => {
                        setFormData((prev) => ({ ...prev, visionConsent: checked }));
                      }}
                      analyzing={smartVisionAnalyzing}
                      analysisResult={smartVisionResult}
                      analysisError={smartVisionError}
                      onRunAnalysis={async () => {
                        const firstPhoto = formData.photos[0];
                        if (!firstPhoto?.file || smartVisionAnalyzing) return;
                        setSmartVisionAnalyzing(true);
                        setSmartVisionError('');
                        try {
                          const scalePxPerCm =
                            calibratedEstimate.calibrated && Number(formData.markerPixelSpan) > 0 && Number(calibratedEstimate.knownMarkerCm) > 0
                              ? Number(formData.markerPixelSpan) / Number(calibratedEstimate.knownMarkerCm)
                              : null;
                          const result = await complaintService.analyzeSmartVision({
                            file: firstPhoto.file,
                            externalConsent: Boolean(formData.visionConsent),
                            title: formData.title,
                            description: formData.description,
                            pixelsPerCm: scalePxPerCm,
                            calibrationMethod: calibratedEstimate.calibrated ? calibratedEstimate.method : ''
                          });
                          setSmartVisionResult(result);
                        } catch (err) {
                          setSmartVisionError(err?.message || 'Smart Vision analysis is temporarily unavailable.');
                        } finally {
                          setSmartVisionAnalyzing(false);
                        }
                      }}
                      onConfirmSuggestion={(suggestedCat, suggestedDesc) => {
                        const mappedId = mapBackendCategoryToFrontendId(suggestedCat);
                        setFormData((prev) => ({
                          ...prev,
                          categoryId: mappedId || prev.categoryId,
                          description: !prev.description && suggestedDesc ? suggestedDesc : prev.description
                        }));
                        showToast('Smart Vision suggestion applied. Please review before submitting.', 'success');
                      }}
                      onChangeCategory={() => {
                        setCurrentStep(1);
                      }}
                      onEditDescription={(suggestedDesc) => {
                        if (suggestedDesc) {
                          setFormData((prev) => ({
                            ...prev,
                            description: prev.description ? prev.description : suggestedDesc
                          }));
                        }
                        setCurrentStep(1);
                      }}
                      onRemovePhoto={() => {
                        setFormData((prev) => ({
                          ...prev,
                          photos: prev.photos.slice(1),
                          calibrationReferenceType: 'NONE',
                          customMarkerCm: '',
                          markerPixelSpan: '',
                          defectLengthPx: '',
                          defectWidthPx: '',
                          aiEstimatedLengthCm: '',
                          aiEstimatedWidthCm: ''
                        }));
                        setSmartVisionResult(null);
                        setSmartVisionError('');
                        setAutoOverlay(null);
                        setAutoMeasureNote('');
                      }}
                    />
                  )}
                </div>
              )}

              {/* STEP 3: Real Geolocation & Tamil Nadu Map Pin */}
              {currentStep === 3 && (
                <div className="space-y-5 animate-fade-in">
                  <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2">
                    <h2 className="font-title text-base font-bold text-on-surface">
                      {t('reportComplaint.step3Heading')}
                    </h2>

                    <button
                      type="button"
                      onClick={() => setShowGeoPrompt(true)}
                      disabled={geoLoading}
                      className="px-3 py-1.5 bg-[#137A70] hover:bg-[#0F625B] text-white text-xs font-semibold rounded-xl flex items-center gap-1.5 transition-all shadow-sm disabled:opacity-60 self-start"
                    >
                      <span className="material-symbols-outlined text-[16px]">my_location</span>
                      <span>{geoLoading ? t('reportComplaint.acquiringGps') : t('reportComplaint.useCurrentLocation')}</span>
                    </button>
                  </div>

                  {/* Geolocation Explanation Dialog/Card */}
                  {showGeoPrompt && (
                    <div className="p-4 bg-teal-50 border border-teal-200 rounded-xl space-y-3 animate-fade-in">
                      <div className="flex items-start gap-3">
                        <span className="material-symbols-outlined text-teal-700 text-2xl shrink-0">location_searching</span>
                        <div className="space-y-1">
                          <h4 className="text-xs font-bold text-teal-900">{t('reportComplaint.requestingGeo')}</h4>
                          <p className="text-xs text-teal-800 leading-relaxed">
                            CivicFix uses your browser's location services to automatically pinpoint the coordinates of this defect and resolve the nearest street address. No background tracking occurs.
                          </p>
                        </div>
                      </div>
                      <div className="flex items-center justify-end gap-2 pt-1">
                        <button
                          type="button"
                          onClick={() => setShowGeoPrompt(false)}
                          className="px-3 py-1 text-xs text-teal-800 hover:bg-teal-100 rounded-lg"
                        >
                          Cancel
                        </button>
                        <button
                          type="button"
                          onClick={handleDetectLocation}
                          className="px-4 py-1.5 bg-teal-700 hover:bg-teal-800 text-white text-xs font-semibold rounded-lg shadow-sm"
                        >
                          Allow & Detect GPS
                        </button>
                      </div>
                    </div>
                  )}

                  {/* Error state & Mobile GPS Guidance Callout (GAP-04) */}
                  {geoError && (
                    <div className="p-3.5 bg-red-50/90 dark:bg-red-950/30 border border-red-200 dark:border-red-900/50 rounded-xl text-xs text-red-700 dark:text-red-300 space-y-2">
                      <div className="flex items-start justify-between gap-3">
                        <div className="flex items-center gap-2">
                          <span className="material-symbols-outlined text-[18px] shrink-0 text-red-600 dark:text-red-400">error</span>
                          <span className="font-medium">{geoError}</span>
                        </div>
                        <button
                          type="button"
                          onClick={handleDetectLocation}
                          className="text-xs font-bold text-red-800 dark:text-red-200 underline hover:no-underline shrink-0"
                        >
                          Retry
                        </button>
                      </div>

                      {/* GPS Permission guidance callout for mobile & desktop */}
                      <div className="p-2.5 bg-white/80 dark:bg-surface-container border border-red-100 dark:border-outline-variant/30 rounded-lg text-[11px] text-on-surface-variant space-y-1.5">
                        <div className="font-semibold text-on-surface flex items-center gap-1.5">
                          <span className="material-symbols-outlined text-[14px] text-primary">info</span>
                          <span>Location Access Guidance</span>
                        </div>
                        <ul className="list-disc list-inside space-y-0.5 text-outline">
                          <li>Tap the <strong>padlock or site settings icon</strong> in your browser address bar to allow Location access.</li>
                          <li>Ensure Device Location / GPS toggle is turned ON in your mobile system settings.</li>
                          <li><strong>Manual alternative:</strong> You can type the street address below or tap directly on the map to position the pin accurately.</li>
                        </ul>
                      </div>
                    </div>
                  )}

                  {/* Success note */}
                  {geoSuccessNote && (
                    <div className="p-3 bg-emerald-50 border border-emerald-200 rounded-xl text-xs text-emerald-800 flex items-center gap-2">
                      <span className="material-symbols-outlined text-[18px] text-emerald-600">check_circle</span>
                      <span>{geoSuccessNote}</span>
                    </div>
                  )}

                  {/* Interactive Tamil Nadu Map Picker */}
                  <div className="space-y-1">
                    <label className="block text-xs font-semibold text-on-surface">
                      Geographic Pinpoint (Tamil Nadu Map)
                    </label>
                    <TamilNaduLocationPicker
                      coordinates={formData.coordinates}
                      onLocationSelect={handleMapLocationSelect}
                      accuracyMeters={formData.accuracyMeters}
                      height="260px"
                    />
                  </div>

                  {/* Address input */}
                  <div className="space-y-1">
                    <div className="flex items-center justify-between">
                      <label className="block text-xs font-semibold text-on-surface" htmlFor="complaint-address">
                        Street Address / Road Cross *
                      </label>
                      <button
                        type="button"
                        onClick={handleLocateAddressOnMap}
                        disabled={geoLoading || !formData.address.trim()}
                        className="text-xs text-primary-container hover:text-primary font-semibold flex items-center gap-1 transition-colors disabled:opacity-50"
                      >
                        <span className="material-symbols-outlined text-[15px]">pin_drop</span>
                        <span>Locate on Map</span>
                      </button>
                    </div>
                    <div className="relative">
                      <span className="material-symbols-outlined absolute left-3 top-2.5 text-tertiary text-[18px]">
                        location_on
                      </span>
                      <input
                        id="complaint-address"
                        type="text"
                        required
                        placeholder="e.g. Anna Salai, Opposite LIC Building, Chennai"
                        value={formData.address}
                        onChange={(e) => setFormData({ ...formData, address: e.target.value })}
                        onBlur={() => {
                          if (formData.address.trim()) {
                            handleLocateAddressOnMap(formData.address);
                          }
                        }}
                        onKeyDown={(e) => {
                          if (e.key === 'Enter') {
                            e.preventDefault();
                            handleLocateAddressOnMap(formData.address);
                          }
                        }}
                        className="w-full pl-9 pr-24 py-2.5 bg-surface-container-low rounded-xl text-sm text-on-surface placeholder:text-outline border border-transparent focus:border-primary-container focus:bg-surface-container-lowest focus:outline-none transition-all"
                      />
                      <button
                        type="button"
                        onClick={() => handleLocateAddressOnMap(formData.address)}
                        disabled={geoLoading || !formData.address.trim()}
                        className="absolute right-2 top-2 px-2.5 py-1 rounded-lg bg-surface-container-lowest hover:bg-primary-container hover:text-white text-primary-container font-semibold text-xs border border-outline-variant/30 transition-all shadow-xs"
                      >
                        {geoLoading ? 'Finding...' : 'Plot Pin'}
                      </button>
                    </div>
                    {errors.address && <p className="text-xs text-error">{errors.address}</p>}

                    {/* Quick Locality Chips for instant pinpoint & coordinate alignment */}
                    <div className="flex items-center gap-1.5 pt-1 overflow-x-auto pb-0.5">
                      <span className="text-[10px] text-tertiary font-bold uppercase tracking-wider shrink-0">
                        {t('reportComplaint.locationQuickLocalities')}
                      </span>
                      {[
                        'Royapuram',
                        'Chettipadu',
                        'Anna Nagar',
                        'T. Nagar',
                        'Velachery',
                        'Guindy',
                        'Tambaram',
                        'Coimbatore',
                        'Madurai'
                      ].map((locName) => (
                        <button
                          key={locName}
                          type="button"
                          onClick={() => handleLocateAddressOnMap(locName)}
                          className="px-2 py-0.5 rounded-lg text-[11px] font-medium bg-surface-container hover:bg-primary-container hover:text-white text-on-surface border border-outline-variant/30 transition-colors whitespace-nowrap"
                        >
                          {locName}
                        </button>
                      ))}
                    </div>
                  </div>

                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                    <div className="space-y-1">
                      <label className="block text-xs font-semibold text-on-surface" htmlFor="complaint-ward">
                        {t('reportComplaint.locationWardLabel')}
                      </label>
                      <input
                        id="complaint-ward"
                        type="text"
                        value={formData.ward}
                        onChange={(e) => setFormData({ ...formData, ward: e.target.value })}
                        className="w-full px-3.5 py-2.5 bg-surface-container-low rounded-xl text-sm text-on-surface"
                      />
                    </div>
                    <div className="space-y-1">
                      <label className="block text-xs font-semibold text-on-surface" htmlFor="complaint-landmark">
                        {t('reportComplaint.locationLandmarkLabel')}
                      </label>
                      <input
                        id="complaint-landmark"
                        type="text"
                        placeholder={t('reportComplaint.locationLandmarkPlaceholder')}
                        value={formData.landmark}
                        onChange={(e) => setFormData({ ...formData, landmark: e.target.value })}
                        className="w-full px-3.5 py-2.5 bg-surface-container-low rounded-xl text-sm text-on-surface"
                      />
                    </div>
                  </div>

                  {/* Coordinates & Accuracy Confirmation */}
                  <div className="p-3 bg-surface-container-low rounded-xl flex items-center justify-between gap-2 text-xs text-tertiary border border-outline-variant/30">
                    <span className="flex items-center gap-1.5 text-primary-container font-semibold">
                      <span className="material-symbols-outlined text-[16px]">sensors</span>
                      <span>
                        {formData.coordinates?.lat != null && formData.coordinates?.lng != null
                          ? `${Number(formData.coordinates.lat).toFixed(5)}° N, ${Number(formData.coordinates.lng).toFixed(5)}° E`
                          : t('reportComplaint.locationCoordsPending')}
                      </span>
                    </span>
                    <span className="font-mono text-[11px] text-tertiary shrink-0">
                      {formData.accuracyMeters
                        ? `±${formData.accuracyMeters}m`
                        : formData.coordinates?.lat != null
                        ? 'Pin'
                        : 'Manual'}
                    </span>
                  </div>

                  {duplicateWarning && (
                    <div data-testid="citizen-duplicate-warning-step3" className="p-3.5 rounded-xl bg-amber-500/10 border border-amber-500/30 text-amber-900 text-xs flex items-start gap-2.5 animate-fade-in">
                      <span className="material-symbols-outlined text-[18px] text-amber-600 shrink-0 mt-0.5">info</span>
                      <div className="space-y-1">
                        <p className="font-semibold text-amber-950">
                          {t('reportComplaint.locationDuplicateTitle', { refId: duplicateWarning.referenceId })}
                        </p>
                        <p className="text-amber-900/80 leading-relaxed">
                          {t('reportComplaint.locationDuplicateDesc', {
                            category: duplicateWarning.category || 'civic',
                            meters: Math.round(duplicateWarning.distanceMeters || 0)
                          })}
                        </p>
                      </div>
                    </div>
                  )}

                  {/* Explicit User Confirmation */}
                  <label className="flex items-start gap-2.5 cursor-pointer text-xs text-on-surface pt-1">
                    <input
                      type="checkbox"
                      checked={formData.locationConfirmed}
                      onChange={(e) => setFormData({ ...formData, locationConfirmed: e.target.checked })}
                      className="mt-0.5 w-4 h-4 text-[#137A70] rounded border-outline-variant focus:ring-[#137A70]"
                    />
                    <span>
                      {t('reportComplaint.locationConfirmLabel')}
                    </span>
                  </label>
                  {errors.locationConfirmed && (
                    <p role="alert" className="text-xs text-error">{errors.locationConfirmed}</p>
                  )}
                </div>
              )}

              {/* STEP 4: Review & Submit */}
              {currentStep === 4 && (
                <div className="space-y-5 animate-fade-in">
                  <h2 className="font-title text-base font-bold text-on-surface">{t('reportComplaint.step4Heading')}</h2>

                  {duplicateWarning && (
                    <div data-testid="citizen-duplicate-warning" className="p-3.5 rounded-xl bg-amber-500/10 border border-amber-500/30 text-amber-900 text-xs flex items-start gap-2.5 animate-fade-in">
                      <span className="material-symbols-outlined text-[18px] text-amber-600 shrink-0 mt-0.5">info</span>
                      <div className="space-y-1">
                        <p className="font-semibold text-amber-950">
                          Similar active report nearby (#{duplicateWarning.referenceId})
                        </p>
                        <p className="text-amber-900/80 leading-relaxed">
                          An active {duplicateWarning.category || 'civic'} issue was recently reported approximately {Math.round(duplicateWarning.distanceMeters)}m from your location. You can still proceed and submit your complaint if this is a separate defect.
                        </p>
                      </div>
                    </div>
                  )}

                  <div className="p-4 rounded-xl bg-surface-container-low space-y-3 border border-outline-variant/30 text-xs">
                    <div className="flex justify-between items-start gap-2">
                      <div>
                        <span className="text-tertiary block text-[10px] uppercase">{t('reportComplaint.reviewTitle')}</span>
                        <h4 className="font-bold text-sm text-on-surface">{formData.title || t('reportComplaint.untitledDefect')}</h4>
                      </div>
                      <div className="flex items-center gap-2 shrink-0">
                        <span className="px-2.5 py-0.5 rounded-full bg-surface-container text-primary-container font-semibold">
                          {t(`categories.${selectedCategoryObj.id}`) || selectedCategoryObj.name}
                        </span>
                        <button
                          type="button"
                          onClick={() => setCurrentStep(1)}
                          className="text-[11px] font-semibold text-primary-container hover:underline"
                        >
                          {t('reportComplaint.reviewEditBtn')}
                        </button>
                      </div>
                    </div>

                    {formData.categoryId === 'others' && formData.otherCategoryDescription && (
                      <p className="text-[11px] text-on-surface-variant">
                        <strong>{t('reportComplaint.otherCategoryLabel') || 'Custom Category'}:</strong> {formData.otherCategoryDescription}
                      </p>
                    )}

                    <div>
                      <span className="text-tertiary block text-[10px] uppercase">{t('reportComplaint.reviewNarrative')}</span>
                      <p className="text-on-surface-variant leading-relaxed">
                        {formData.description || t('reportComplaint.noDescriptionProvided')}
                      </p>
                    </div>

                    <div>
                      <span className="text-tertiary block text-[10px] uppercase">{t('reportComplaint.reviewPriority')}</span>
                      <span className="font-semibold text-on-surface">{formData.priority}</span>
                    </div>

                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-2 pt-2 border-t border-outline-variant/30">
                      <div>
                        <div className="flex items-center justify-between">
                          <span className="text-tertiary block text-[10px] uppercase">{t('reportComplaint.reviewLocation')}</span>
                          <button
                            type="button"
                            onClick={() => setCurrentStep(3)}
                            className="text-[11px] font-semibold text-primary-container hover:underline"
                          >
                            {t('reportComplaint.reviewEditBtn')}
                          </button>
                        </div>
                        <span className="font-semibold text-on-surface">{formData.address}</span>
                      </div>
                      <div>
                        <span className="text-tertiary block text-[10px] uppercase">{t('reportComplaint.step3Title')}</span>
                        <span className="font-mono text-on-surface">
                          {formData.coordinates?.lat != null && formData.coordinates?.lng != null
                            ? `${Number(formData.coordinates.lat).toFixed(4)}° N, ${Number(formData.coordinates.lng).toFixed(4)}° E`
                            : t('reportComplaint.reviewCoordsPending')}
                        </span>
                      </div>
                    </div>

                    {/* Attached Photos Preview */}
                    <div className="pt-2 border-t border-outline-variant/30">
                      <div className="flex items-center justify-between mb-1.5">
                        <span className="text-tertiary block text-[10px] uppercase">
                          {t('reportComplaint.reviewEvidence')} ({formData.photos.length})
                        </span>
                        <button
                          type="button"
                          onClick={() => setCurrentStep(2)}
                          className="text-[11px] font-semibold text-primary-container hover:underline"
                        >
                          {t('reportComplaint.reviewEditBtn')}
                        </button>
                      </div>
                      {formData.photos.length > 0 ? (
                        <div className="flex gap-2 overflow-x-auto pb-1">
                          {formData.photos.map((p, idx) => (
                            <img
                              key={idx}
                              src={p.url}
                              alt={p.name || `evidence ${idx + 1}`}
                              className="w-16 h-12 object-cover rounded-lg border border-outline-variant/40 shrink-0"
                            />
                          ))}
                        </div>
                      ) : (
                        <p className="text-tertiary italic">{t('reportComplaint.reviewNoPhotos')}</p>
                      )}
                    </div>

                    {/* Optional Measurements Summary */}
                    <div className="pt-2 border-t border-outline-variant/30">
                      <span className="text-tertiary block text-[10px] uppercase">{t('reportComplaint.reviewMeasurements')}</span>
                      <span className="text-on-surface">
                        {formData.citizenConfirmedLengthCm || formData.citizenConfirmedWidthCm
                          ? `${formData.citizenConfirmedLengthCm || '?'} cm × ${formData.citizenConfirmedWidthCm || '?'} cm`
                          : calibratedEstimate.calibrated
                          ? `${calibratedEstimate.estimatedLengthCm} cm × ${calibratedEstimate.estimatedWidthCm} cm (${t('reportComplaint.measurementStatusCalibrated')})`
                          : t('reportComplaint.reviewMeasurementsNone')}
                      </span>
                    </div>

                    {features.visionEnabled && (
                      <div className="pt-2 border-t border-outline-variant/30 flex justify-between items-center text-xs" data-testid="review-vision-consent">
                        <span className="text-tertiary">Photo Analysis Consent:</span>
                        <span className="font-semibold text-on-surface">
                          {formData.visionConsent ? 'Granted (Optional)' : 'Not granted'}
                        </span>
                      </div>
                    )}
                  </div>

                  <div className="p-3.5 bg-surface-container-low rounded-xl text-xs text-on-surface-variant space-y-1 border border-outline-variant/30">
                    <p className="font-semibold text-on-surface flex items-center gap-1.5">
                      <span className="material-symbols-outlined text-[16px] text-emerald-600">verified_user</span>
                      <span>{t('reportComplaint.backendConnectedTitle')}</span>
                    </p>
                    <p className="text-[11px] text-tertiary leading-relaxed">
                      {t('reportComplaint.backendConnectedDesc')}
                    </p>
                  </div>
                </div>
              )}

              {/* Navigation Controls */}
              <div className="flex items-center justify-between pt-4 border-t border-outline-variant/30">
                {currentStep > 1 ? (
                  <button
                    type="button"
                    onClick={handlePrevStep}
                    className="px-4 py-2 text-xs font-semibold text-on-surface hover:bg-surface-container rounded-xl transition-colors"
                  >
                    ← {t('common.back')}
                  </button>
                ) : (
                  <div />
                )}

                {currentStep < 4 ? (
                  <button
                    type="button"
                    onClick={handleNextStep}
                    className="px-5 py-2.5 bg-primary-container hover:bg-primary text-white text-xs font-semibold rounded-xl flex items-center gap-1.5 shadow-sm transition-all"
                  >
                    <span>{t('reportComplaint.continueButton', { step: currentStep + 1 })}</span>
                    <span className="material-symbols-outlined text-[16px]">arrow_forward</span>
                  </button>
                ) : (
                  <button
                    type="submit"
                    disabled={submitting}
                    className="px-6 py-2.5 bg-[#137A70] hover:bg-[#0F625B] text-white text-xs font-semibold rounded-xl flex items-center gap-2 shadow-sm transition-all disabled:opacity-50"
                  >
                    {submitting ? (
                      <>
                        <span className="material-symbols-outlined animate-spin text-[16px]">progress_activity</span>
                        <span>{t('reportComplaint.submittingButton')}</span>
                      </>
                    ) : (
                      <>
                        <span className="material-symbols-outlined text-[18px]">send</span>
                        <span>{t('reportComplaint.submitButton')}</span>
                      </>
                    )}
                  </button>
                )}
              </div>
            </div>

            {/* Right Side: Automated Intake & Verification Advisory (5 cols) */}
            <div className="lg:col-span-5 bg-surface-container-lowest rounded-2xl p-6 shadow-sm border border-outline-variant/30 space-y-5">
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-2">
                  <span className="material-symbols-outlined text-primary-container text-[22px]">info</span>
                  <h3 className="font-title text-sm font-bold text-on-surface">{t('reportComplaint.intakeNoticeTitle')}</h3>
                </div>
                <span className="text-[10px] font-bold text-primary-container bg-primary/10 px-2.5 py-0.5 rounded-full uppercase tracking-wider">
                  {t('reportComplaint.intakeNoticeBadge')}
                </span>
              </div>

              <div className="p-3.5 rounded-xl bg-surface-container-low space-y-2 border border-outline-variant/30 text-xs">
                <span className="text-tertiary block text-[10px] uppercase font-bold">{t('reportComplaint.intakeNoticeSelectedCategory')}</span>
                <p className="font-bold text-on-surface flex items-center gap-1.5">
                  <span className="material-symbols-outlined text-[16px] text-primary-container">
                    {selectedCategoryObj.icon}
                  </span>
                  <span>{selectedCategoryObj.name}</span>
                </p>
                <p className="text-[11px] text-on-surface-variant">
                  {t('reportComplaint.intakeNoticeRegisteredUnder', { category: selectedCategoryObj.name })}
                </p>
              </div>

              <div className="space-y-3 text-xs text-on-surface-variant">
                <div className="flex items-start gap-2">
                  <span className="material-symbols-outlined text-primary text-[16px] shrink-0 mt-0.5">
                    rule
                  </span>
                  <p>
                    <strong className="text-on-surface">{t('reportComplaint.intakeNoticeAutomatedTriageLabel')}</strong> {t('reportComplaint.intakeNoticeAutomatedTriageDesc')}
                  </p>
                </div>

                <div className="flex items-start gap-2">
                  <span className="material-symbols-outlined text-primary-container text-[16px] shrink-0 mt-0.5">
                    share_location
                  </span>
                  <p>
                    <strong className="text-on-surface">{t('reportComplaint.intakeNoticeSpatialLabel')}</strong> {t('reportComplaint.intakeNoticeSpatialDesc')}
                  </p>
                </div>

                <div className="flex items-start gap-2">
                  <span className="material-symbols-outlined text-emerald-600 text-[16px] shrink-0 mt-0.5">
                    verified_user
                  </span>
                  <p>
                    <strong className="text-on-surface">{t('reportComplaint.intakeNoticeOfficerLabel')}</strong> {t('reportComplaint.intakeNoticeOfficerDesc')}
                  </p>
                </div>
              </div>

              <div className="pt-2 border-t border-outline-variant/30">
                <span className="text-[11px] text-tertiary font-mono block">
                  {t('reportComplaint.intakeNoticeFooter')}
                </span>
              </div>

              {/* Phase 7: AI & Intelligence Transparency Panel */}
              <div className="pt-4 border-t border-outline-variant/40 space-y-3" data-testid="ai-transparency-panel">
                <div className="flex items-center justify-between">
                  <h4 className="font-title text-xs font-bold text-on-surface uppercase tracking-wider">
                    {t('reportComplaint.aiTransparencyTitle')}
                  </h4>
                  <span className="text-[10px] font-semibold text-primary-container bg-primary/10 px-2 py-0.5 rounded-full">
                    {t('reportComplaint.aiTransparencyBadge')}
                  </span>
                </div>

                <div className="space-y-2 text-[11px]">
                  {[
                    { key: 'aiCapTriage', descKey: 'aiCapTriageDesc', status: 'AVAILABLE' },
                    { key: 'aiCapCategory', descKey: 'aiCapCategoryDesc', status: 'AVAILABLE' },
                    { key: 'aiCapPriority', descKey: 'aiCapPriorityDesc', status: 'AVAILABLE' },
                    { key: 'aiCapSpatial', descKey: 'aiCapSpatialDesc', status: 'AVAILABLE' },
                    { key: 'aiCapMultilingual', descKey: 'aiCapMultilingualDesc', status: 'AVAILABLE' },
                    {
                      key: 'aiCapVision',
                      descKey: 'aiCapVisionDesc',
                      status: features.visionEnabled ? 'AVAILABLE' : 'DISABLED'
                    }
                  ].map((cap) => (
                    <div key={cap.key} className="p-2.5 rounded-xl bg-surface-container-low border border-outline-variant/30 space-y-1">
                      <div className="flex items-center justify-between gap-2">
                        <span className="font-semibold text-on-surface">{t(`reportComplaint.${cap.key}`)}</span>
                        <span
                          className={`px-2 py-0.5 rounded-full text-[10px] font-semibold shrink-0 ${
                            cap.status === 'AVAILABLE'
                              ? 'bg-emerald-50 text-emerald-700 border border-emerald-200'
                              : 'bg-slate-100 text-slate-600 border border-slate-200'
                          }`}
                        >
                          {cap.status === 'AVAILABLE'
                            ? t('reportComplaint.aiStatusAvailable')
                            : t('reportComplaint.aiStatusDisabled')}
                        </span>
                      </div>
                      <p className="text-on-surface-variant leading-snug">{t(`reportComplaint.${cap.descKey}`)}</p>
                    </div>
                  ))}
                </div>

                <p className="text-[11px] text-tertiary leading-relaxed">
                  {t('reportComplaint.aiAdvisoryDisclaimer')}
                </p>
              </div>
            </div>
          </div>
        </form>
      )}
    </div>
  );
};

export default ReportComplaintPage;
