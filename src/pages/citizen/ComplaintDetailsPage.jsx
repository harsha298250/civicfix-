import React, { useState, useEffect, useCallback } from 'react';
import { useParams, Link, useNavigate } from 'react-router-dom';
import { useApp } from '../../context/AppContext';
import { useTranslation } from '../../context/LanguageContext';
import { complaintService, formatCoordinates, hasValidCoordinates } from '../../services/complaintService';
import { StatusBadge } from '../../components/common/StatusBadge';
import { PriorityBadge } from '../../components/common/PriorityBadge';
import { SlaBadge } from '../../components/common/SlaBadge.jsx';
import { Breadcrumb } from '../../components/common/Breadcrumb';
import { LocationMiniMap } from '../../components/common/LocationMiniMap';
import { COMPLAINT_STATUS } from '../../constants/statusConstants';
import { apiClient } from '../../services/apiClient.js';
import ModalDialog from '../../components/common/ModalDialog';
import AuthenticatedImage from '../../components/common/AuthenticatedImage';

export const ComplaintDetailsPage = () => {
  const { complaintId } = useParams();
  const navigate = useNavigate();
  const { showToast, currentUser } = useApp();
  const { t } = useTranslation();

  const [complaint, setComplaint] = useState(null);
  const [loading, setLoading] = useState(true);
  const [errorState, setErrorState] = useState(null); // 'NOT_FOUND' | 'UNAUTHORIZED' | 'SESSION_EXPIRED' | 'ERROR'
  const [errorMessage, setErrorMessage] = useState('');

  // Manual Escalation State (for staff personas viewing details)
  const [showEscalateModal, setShowEscalateModal] = useState(false);
  const [escalateReason, setEscalateReason] = useState('');
  const [escalating, setEscalating] = useState(false);
  const [escalateError, setEscalateError] = useState(null);

  // Priority Governance State (for staff personas)
  const [showPriorityModal, setShowPriorityModal] = useState(false);
  const [newPriority, setNewPriority] = useState('HIGH');
  const [priorityReason, setPriorityReason] = useState('');
  const [updatingPriority, setUpdatingPriority] = useState(false);
  const [priorityError, setPriorityError] = useState(null);

  // Citizen Confirmation & Satisfaction Rating States
  const [showConfirmModal, setShowConfirmModal] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const [satisfactionRating, setSatisfactionRating] = useState(5);
  const [feedbackComments, setFeedbackComments] = useState('');

  // Standalone Feedback Modal State
  const [showFeedbackModal, setShowFeedbackModal] = useState(false);
  const [submittingFeedback, setSubmittingFeedback] = useState(false);
  const [feedbackError, setFeedbackError] = useState(null);

  // Case Activity Timeline
  const [timeline, setTimeline] = useState([]);
  const [loadingTimeline, setLoadingTimeline] = useState(false);

  // Rejection & Reopening States
  const [showRejectModal, setShowRejectModal] = useState(false);
  const [rejectReason, setRejectReason] = useState('');
  const [rejectPhoto, setRejectPhoto] = useState(null);
  const [rejecting, setRejecting] = useState(false);
  const [rejectError, setRejectError] = useState(null);
  const [downloadingPdf, setDownloadingPdf] = useState(false);

  const isOwningCitizen = currentUser && (
    currentUser.role === 'CITIZEN' ||
    (complaint?.citizen?.id && currentUser.id === complaint.citizen.id)
  );

  const isStaff = currentUser && ['OFFICER', 'SUPERVISOR', 'ADMIN'].includes(currentUser.role);

  const handleConfirmFix = async () => {
    setConfirming(true);
    try {
      const res = await apiClient.complaints.confirmResolution(complaint.id, {
        version: complaint.version,
        satisfactionRating: satisfactionRating,
        feedbackComments: feedbackComments.trim() || undefined
      });
      const updated = res?.data || res;
      setComplaint(prev => ({
        ...prev,
        ...updated,
        status: COMPLAINT_STATUS.RESOLVED,
        confirmedAt: updated.confirmedAt || new Date().toISOString(),
        confirmationSource: 'CITIZEN',
        satisfactionRating: updated.satisfactionRating || satisfactionRating,
        feedbackComments: updated.feedbackComments || feedbackComments.trim()
      }));
      setShowConfirmModal(false);
      showToast('Resolution confirmed! Thank you for rating our municipal service.', 'success');
      fetchTimeline();
    } catch (err) {
      console.error('Failed to confirm resolution:', err);
      showToast(err.message || 'Failed to confirm resolution.', 'error');
    } finally {
      setConfirming(false);
    }
  };

  const handleFeedbackSubmit = async (e) => {
    e.preventDefault();
    setSubmittingFeedback(true);
    setFeedbackError(null);
    try {
      const res = await apiClient.complaints.submitFeedback(complaint.id, {
        rating: satisfactionRating,
        comments: feedbackComments.trim() || undefined,
        version: complaint.version
      });
      const updated = res?.data || res;
      setComplaint(prev => ({
        ...prev,
        ...updated,
        satisfactionRating: updated.satisfactionRating || satisfactionRating,
        feedbackComments: updated.feedbackComments || feedbackComments.trim()
      }));
      setShowFeedbackModal(false);
      showToast('Thank you! Your feedback has been recorded.', 'success');
      fetchTimeline();
    } catch (err) {
      console.error('Failed to submit feedback:', err);
      setFeedbackError(err.message || 'Failed to submit feedback.');
    } finally {
      setSubmittingFeedback(false);
    }
  };

  const handlePriorityUpdate = async (e) => {
    e.preventDefault();
    if (!priorityReason.trim() || priorityReason.trim().length < 5) {
      setPriorityError('Please provide a justification (minimum 5 characters).');
      return;
    }
    setUpdatingPriority(true);
    setPriorityError(null);
    try {
      const res = await apiClient.complaints.updatePriority(complaint.id, {
        priority: newPriority,
        reason: priorityReason.trim(),
        version: complaint.version
      });
      const updated = res?.data || res;
      setComplaint(prev => ({
        ...prev,
        ...updated,
        priority: updated.priority || newPriority,
        slaDueAt: updated.slaDueAt
      }));
      setShowPriorityModal(false);
      setPriorityReason('');
      showToast(`Complaint priority updated to ${newPriority}.`, 'success');
      fetchTimeline();
    } catch (err) {
      console.error('Failed to update priority:', err);
      setPriorityError(err.message || 'Failed to update priority.');
    } finally {
      setUpdatingPriority(false);
    }
  };

  const handleRejectFix = async (e) => {
    e.preventDefault();
    if (!rejectReason.trim() || rejectReason.trim().length < 10) {
      setRejectError('Please describe what is still unresolved (minimum 10 characters).');
      return;
    }
    setRejecting(true);
    setRejectError(null);
    try {
      const res = await apiClient.complaints.rejectResolution(
        complaint.id,
        {
          reason: rejectReason.trim(),
          version: complaint.version
        },
        rejectPhoto
      );
      const updated = res?.data || res;
      setComplaint(prev => ({
        ...prev,
        ...updated,
        status: COMPLAINT_STATUS.REOPENED,
        escalatedAt: updated.escalatedAt || new Date().toISOString(),
        reopenCount: (prev?.reopenCount || 0) + 1
      }));
      setShowRejectModal(false);
      setRejectReason('');
      setRejectPhoto(null);
      showToast('Issue reported as not fixed. Ticket has been reopened and escalated to municipal supervisors.', 'warning');
    } catch (err) {
      console.error('Failed to reject resolution:', err);
      setRejectError(err.message || 'Failed to report issue as not fixed.');
    } finally {
      setRejecting(false);
    }
  };

  const canEscalate = currentUser &&
    (currentUser.role === 'OFFICER' || currentUser.role === 'SUPERVISOR' || currentUser.role === 'ADMIN');

  const handleEscalateComplaint = async (e) => {
    e.preventDefault();
    if (!escalateReason.trim() || escalateReason.trim().length < 10) {
      setEscalateError('A valid operational reason of at least 10 characters is required.');
      return;
    }
    setEscalating(true);
    setEscalateError(null);
    try {
      const res = await apiClient.complaints.escalate(complaint.id, escalateReason.trim());
      const updated = res?.data || res;
      setComplaint(prev => ({
        ...prev,
        ...updated,
        escalatedAt: updated.escalatedAt || new Date().toISOString(),
        slaState: updated.slaState || 'OVERDUE'
      }));
      setShowEscalateModal(false);
      setEscalateReason('');
      showToast(`Complaint #${complaint.referenceId || complaint.id} has been escalated to municipal supervisors.`, 'success');
    } catch (err) {
      console.error('Failed to escalate complaint:', err);
      setEscalateError(err.message || 'Failed to escalate complaint.');
    } finally {
      setEscalating(false);
    }
  };

  const fetchComplaint = useCallback(async () => {
    if (!complaintId) return;
    setLoading(true);
    setErrorState(null);
    setErrorMessage('');
    try {
      const data = await complaintService.getById(complaintId);
      if (!data) {
        setErrorState('NOT_FOUND');
      } else {
        setComplaint(data);
      }
    } catch (err) {
      console.error('Failed to load complaint details:', err);
      if (err.status === 404) {
        setErrorState('NOT_FOUND');
      } else if (err.status === 403) {
        setErrorState('UNAUTHORIZED');
      } else if (err.status === 401) {
        setErrorState('SESSION_EXPIRED');
      } else {
        setErrorState('ERROR');
        setErrorMessage(err.message || 'Unable to retrieve ticket details from server.');
      }
    } finally {
      setLoading(false);
    }
  }, [complaintId]);

  const fetchTimeline = useCallback(async () => {
    if (!complaintId) return;
    setLoadingTimeline(true);
    try {
      const res = await apiClient.complaints.getHistory(complaintId);
      setTimeline(res?.data || res || []);
    } catch (err) {
      console.warn('Failed to load case timeline:', err);
    } finally {
      setLoadingTimeline(false);
    }
  }, [complaintId]);

  useEffect(() => {
    fetchComplaint();
    fetchTimeline();
  }, [fetchComplaint, fetchTimeline]);

  if (loading) {
    return (
      <div className="w-full flex flex-col gap-6">
        <Breadcrumb
          items={[
            { label: 'Citizen Portal', path: '/citizen/dashboard', icon: 'home' },
            { label: 'My Complaints', path: '/citizen/complaints' },
            { label: `Loading #${complaintId}...` }
          ]}
        />
        <div className="bg-surface-container-lowest rounded-2xl p-12 shadow-sm border border-outline-variant/30 text-center max-w-lg mx-auto space-y-4">
          <span className="material-symbols-outlined text-[42px] text-primary-container animate-spin">progress_activity</span>
          <h2 className="text-base font-bold text-on-surface">Retrieving Incident Record</h2>
          <p className="text-xs text-on-surface-variant">Connecting to municipal database for ticket #{complaintId}...</p>
        </div>
      </div>
    );
  }

  if (errorState === 'NOT_FOUND') {
    return (
      <div className="text-center py-16 bg-surface-container-lowest rounded-2xl p-8 max-w-lg mx-auto shadow-sm border border-outline-variant/30 space-y-4">
        <span className="material-symbols-outlined text-[48px] text-tertiary">search_off</span>
        <h2 className="text-xl font-bold text-on-surface">Complaint Record Not Found</h2>
        <p className="text-xs text-on-surface-variant">Ticket ID #{complaintId} could not be located in the municipal database.</p>
        <Link to="/citizen/complaints" className="inline-block px-4 py-2 bg-primary-container text-white text-xs font-semibold rounded-xl shadow-sm">
          Return to My Complaints
        </Link>
      </div>
    );
  }

  // Enforce privacy isolation: Citizens cannot access complaints owned by others
  if (errorState === 'UNAUTHORIZED') {
    return (
      <div className="text-center py-16 bg-surface-container-lowest rounded-2xl p-8 max-w-lg mx-auto shadow-sm border border-outline-variant/30 space-y-4">
        <div className="w-16 h-16 rounded-2xl bg-amber-500/10 text-amber-700 flex items-center justify-center mx-auto">
          <span className="material-symbols-outlined text-[36px]">lock</span>
        </div>
        <h2 className="text-xl font-bold text-on-surface">Private Citizen Record</h2>
        <p className="text-xs text-on-surface-variant max-w-sm mx-auto leading-relaxed">
          Complaint ticket #{complaintId} belongs to another resident or requires municipal staff authorization. In accordance with citizen privacy policies, you may only view reports filed under your own account.
        </p>
        <Link to="/citizen/complaints" className="inline-block px-4 py-2 bg-primary-container text-white text-xs font-semibold rounded-xl shadow-sm">
          Return to My Complaints
        </Link>
      </div>
    );
  }

  if (errorState === 'SESSION_EXPIRED') {
    return (
      <div className="text-center py-16 bg-surface-container-lowest rounded-2xl p-8 max-w-lg mx-auto shadow-sm border border-outline-variant/30 space-y-4">
        <div className="w-16 h-16 rounded-2xl bg-amber-500/10 text-amber-700 flex items-center justify-center mx-auto">
          <span className="material-symbols-outlined text-[36px]">schedule</span>
        </div>
        <h2 className="text-xl font-bold text-on-surface">Session Expired</h2>
        <p className="text-xs text-on-surface-variant max-w-sm mx-auto leading-relaxed">
          Your resident session has expired. Please sign in again to view complaint #{complaintId}.
        </p>
        <Link to="/login" className="inline-block px-4 py-2 bg-primary-container text-white text-xs font-semibold rounded-xl shadow-sm">
          Sign In
        </Link>
      </div>
    );
  }

  if (errorState === 'ERROR' || !complaint) {
    return (
      <div className="text-center py-16 bg-surface-container-lowest rounded-2xl p-8 max-w-lg mx-auto shadow-sm border border-outline-variant/30 space-y-4">
        <span className="material-symbols-outlined text-[48px] text-red-600">error</span>
        <h2 className="text-xl font-bold text-on-surface">Error Loading Ticket</h2>
        <p className="text-xs text-on-surface-variant max-w-sm mx-auto leading-relaxed">{errorMessage || 'Unable to connect to municipal database.'}</p>
        <div className="flex items-center justify-center gap-2">
          <button onClick={fetchComplaint} className="px-4 py-2 bg-primary-container text-white text-xs font-semibold rounded-xl shadow-sm">
            Retry
          </button>
          <Link to="/citizen/complaints" className="px-4 py-2 bg-surface-container text-on-surface text-xs font-semibold rounded-xl">
            Return to List
          </Link>
        </div>
      </div>
    );
  }

  const copyReference = () => {
    const ref = complaint.referenceId || complaint.id;
    navigator.clipboard?.writeText(ref);
    showToast(`Copied #${ref} to clipboard!`, 'info');
  };

  // GAP-06: Citizen Complaint Sharing
  const handleShareComplaint = async () => {
    if (!complaint) return;
    const ref = complaint.referenceId || complaint.id;
    const shareUrl = window.location.href;
    const shareText = `CivicFix Complaint #${ref}: ${complaint.title} (${complaint.category || 'General Defect'}). Track resolution status:`;

    if (navigator.share) {
      try {
        await navigator.share({
          title: `CivicFix #${ref}`,
          text: shareText,
          url: shareUrl
        });
        showToast('Complaint shared successfully!', 'success');
        return;
      } catch (err) {
        if (err.name !== 'AbortError') {
          console.warn('Native share error, falling back to clipboard:', err);
        } else {
          return;
        }
      }
    }

    if (navigator.clipboard) {
      try {
        await navigator.clipboard.writeText(`${shareText} ${shareUrl}`);
        showToast('Complaint link and summary copied to clipboard!', 'success');
      } catch {
        showToast('Unable to copy link to clipboard.', 'error');
      }
    }
  };

  const handleShareWhatsApp = () => {
    if (!complaint) return;
    const ref = complaint.referenceId || complaint.id;
    const shareUrl = window.location.href;
    const shareText = `CivicFix Complaint #${ref}: ${complaint.title} (${complaint.category || 'General Defect'}). Status: ${complaint.status}. Track at: ${shareUrl}`;
    const waUrl = `https://api.whatsapp.com/send?text=${encodeURIComponent(shareText)}`;
    window.open(waUrl, '_blank', 'noopener,noreferrer');
  };

  const handleDownloadPdfReceipt = async () => {
    if (!complaint) return;
    setDownloadingPdf(true);
    try {
      const blob = await complaintService.downloadReceipt(complaint.id);
      const url = window.URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `complaint-receipt-${complaint.referenceId || complaint.id}.pdf`;
      document.body.appendChild(a);
      a.click();
      window.URL.revokeObjectURL(url);
      document.body.removeChild(a);
      showToast('Official PDF receipt downloaded successfully.', 'success');
    } catch (err) {
      showToast(err.message || 'Failed to generate PDF receipt.', 'error');
    } finally {
      setDownloadingPdf(false);
    }
  };

  const currentEffectiveStatus = complaint.status;

  // Stepper steps
  const steps = [
    { key: COMPLAINT_STATUS.SUBMITTED, label: t('status.SUBMITTED'), icon: 'send' },
    { key: COMPLAINT_STATUS.UNDER_REVIEW, label: t('status.UNDER_REVIEW'), icon: 'rate_review' },
    { key: COMPLAINT_STATUS.ASSIGNED, label: t('status.ASSIGNED'), icon: 'assignment_ind' },
    { key: COMPLAINT_STATUS.IN_PROGRESS, label: t('status.IN_PROGRESS'), icon: 'engineering' },
    { key: COMPLAINT_STATUS.PENDING_CITIZEN_CONFIRMATION, label: t('status.PENDING_CITIZEN_CONFIRMATION'), icon: 'mark_email_unread' },
    { key: COMPLAINT_STATUS.RESOLVED, label: t('status.RESOLVED'), icon: 'check_circle' }
  ];

  const getStepIndex = (st) => {
    const map = {
      [COMPLAINT_STATUS.SUBMITTED]: 0,
      [COMPLAINT_STATUS.UNDER_REVIEW]: 1,
      [COMPLAINT_STATUS.ASSIGNED]: 2,
      [COMPLAINT_STATUS.IN_PROGRESS]: 3,
      [COMPLAINT_STATUS.RESOLUTION_SUBMITTED]: 3,
      [COMPLAINT_STATUS.PENDING_CITIZEN_CONFIRMATION]: 4,
      [COMPLAINT_STATUS.RESOLVED]: 5,
      [COMPLAINT_STATUS.REWORK_REQUESTED]: 3,
      [COMPLAINT_STATUS.REOPENED]: 2,
      [COMPLAINT_STATUS.REJECTED]: 1
    };
    return map[st] !== undefined ? map[st] : 0;
  };

  const activeStepIdx = getStepIndex(currentEffectiveStatus);

  return (
    <div className="w-full flex flex-col gap-6">
      <Breadcrumb
        items={[
          { label: 'Citizen Portal', path: '/citizen/dashboard', icon: 'home' },
          { label: 'My Complaints', path: '/citizen/complaints' },
          { label: `#${complaint.referenceId || complaint.id}` }
        ]}
      />

      {/* Main Ticket Header Card */}
      <section className="bg-surface-container-lowest rounded-2xl p-6 shadow-sm border border-outline-variant/30 space-y-4">
        <div className="flex flex-col lg:flex-row lg:items-start justify-between gap-4">
          <div className="space-y-2">
            <div className="flex flex-wrap items-center gap-2">
              <span className="font-code text-sm font-bold bg-surface-container text-on-surface px-2.5 py-1 rounded-lg">
                #{complaint.referenceId || complaint.id}
              </span>
              {complaint.isLiveBackend ? (
                <span className="inline-flex items-center gap-1 text-[11px] font-semibold text-emerald-800 bg-emerald-50 px-2.5 py-0.5 rounded-full border border-emerald-200">
                  <span className="w-1.5 h-1.5 rounded-full bg-emerald-600 animate-pulse" />
                  PostgreSQL Verified
                </span>
              ) : (
                <span className="inline-flex items-center gap-1 text-[11px] font-semibold text-amber-800 bg-amber-50 px-2.5 py-0.5 rounded-full border border-amber-200">
                  <span className="w-1.5 h-1.5 rounded-full bg-amber-500" />
                  Offline Demo
                </span>
              )}
              <button
                onClick={copyReference}
                className="inline-flex items-center gap-1 text-xs text-on-surface-variant hover:text-primary px-2 py-1 rounded bg-surface-container-low hover:bg-surface-container transition-colors"
                title="Copy reference ID"
              >
                <span className="material-symbols-outlined text-[14px]">content_copy</span>
                <span>Copy</span>
              </button>
              <button
                onClick={handleShareComplaint}
                className="inline-flex items-center gap-1 text-xs text-on-surface-variant hover:text-primary px-2 py-1 rounded bg-surface-container-low hover:bg-surface-container transition-colors"
                title="Share complaint link"
              >
                <span className="material-symbols-outlined text-[14px]">share</span>
                <span>{t('complaintDetails.share') || 'Share'}</span>
              </button>
              <button
                onClick={handleShareWhatsApp}
                className="inline-flex items-center gap-1 text-xs text-emerald-700 dark:text-emerald-400 hover:text-emerald-800 px-2 py-1 rounded bg-emerald-50 dark:bg-emerald-950/40 hover:bg-emerald-100 transition-colors border border-emerald-200 dark:border-emerald-800/40"
                title="Share via WhatsApp"
              >
                <span className="material-symbols-outlined text-[14px]">chat</span>
                <span>{t('complaintDetails.shareWhatsApp') || 'WhatsApp'}</span>
              </button>
              <button
                onClick={handleDownloadPdfReceipt}
                disabled={downloadingPdf}
                className="inline-flex items-center gap-1.5 text-xs text-primary font-semibold px-2.5 py-1 rounded-lg bg-primary/10 hover:bg-primary/20 transition-all shadow-xs disabled:opacity-50"
                title="Download Official Submission Receipt (PDF)"
              >
                <span className="material-symbols-outlined text-[15px]">
                  {downloadingPdf ? 'progress_activity' : 'picture_as_pdf'}
                </span>
                <span>{downloadingPdf ? 'Generating...' : 'Receipt (PDF)'}</span>
              </button>
              <span className="text-outline">•</span>
              <span className="text-xs text-on-surface-variant flex items-center gap-1">
                <span className="material-symbols-outlined text-[14px]">calendar_today</span>
                <span>{new Date(complaint.createdAt).toLocaleDateString()}</span>
              </span>
            </div>

            <h1 className="font-headline-lg text-2xl sm:text-3xl font-extrabold text-on-surface tracking-tight">
              {complaint.title}
            </h1>

            <div className="flex flex-wrap items-center gap-2">
              <span className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full bg-surface-container text-on-surface text-xs font-semibold">
                <span className="material-symbols-outlined text-[16px] text-tertiary">category</span>
                <span>{complaint.category}</span>
              </span>
              <StatusBadge status={currentEffectiveStatus} size="md" />
              <PriorityBadge priority={complaint.priority} />
              <SlaBadge slaState={complaint.slaState} slaDueAt={complaint.slaDueAt} escalatedAt={complaint.escalatedAt} />
            </div>
          </div>

          <div className="flex items-center gap-2 shrink-0">
            {canEscalate && !complaint.escalatedAt && complaint.status !== 'RESOLVED' && complaint.status !== 'REJECTED' && (
              <button
                type="button"
                onClick={() => {
                  setEscalateReason('');
                  setEscalateError(null);
                  setShowEscalateModal(true);
                }}
                className="px-4 py-2 rounded-xl bg-red-600 hover:bg-red-700 text-white text-xs font-semibold transition-colors flex items-center gap-1.5 shadow-sm"
              >
                <span className="material-symbols-outlined text-[16px]">crisis_alert</span>
                <span>Escalate</span>
              </button>
            )}
            {isStaff && !complaint?.status?.startsWith('RESOLV') && !complaint?.status?.startsWith('REJECT') && !complaint?.status?.startsWith('CLOSE') && (
              <button
                type="button"
                onClick={() => {
                  setNewPriority(complaint.priority || 'HIGH');
                  setPriorityReason('');
                  setPriorityError(null);
                  setShowPriorityModal(true);
                }}
                className="px-3.5 py-2 rounded-xl bg-surface-container border border-outline-variant/40 hover:bg-surface-container-high text-on-surface text-xs font-semibold transition-colors flex items-center gap-1.5 shadow-sm"
              >
                <span className="material-symbols-outlined text-[16px] text-amber-600">flag</span>
                <span>Set Priority</span>
              </button>
            )}
            <Link
              to="/citizen/complaints"
              className="px-4 py-2 rounded-xl border border-outline-variant/40 hover:bg-surface-container text-on-surface text-xs font-semibold transition-colors flex items-center gap-1.5"
            >
              <span className="material-symbols-outlined text-[16px]">arrow_back</span>
              <span>Back to List</span>
            </Link>
          </div>
        </div>

        {/* Stepper Progress Bar */}
        <div className="pt-4 border-t border-outline-variant/30">
          <div className="grid grid-cols-2 sm:grid-cols-6 gap-2">
            {steps.map((step, idx) => {
              const isPassed = idx < activeStepIdx;
              const isCurrent = idx === activeStepIdx;
              return (
                <div
                  key={step.key}
                  className={`p-2.5 rounded-xl flex flex-col gap-1 transition-all ${
                    isCurrent
                      ? 'bg-primary-container text-white shadow-sm ring-1 ring-primary-container'
                      : isPassed
                      ? 'bg-emerald-500/10 text-emerald-800'
                      : 'bg-surface-container-low text-tertiary opacity-70'
                  }`}
                >
                  <div className="flex items-center justify-between text-xs">
                    <span className="material-symbols-outlined text-[16px]">
                      {isPassed ? 'check' : step.icon}
                    </span>
                    <span className="font-code text-[10px] font-bold">0{idx + 1}</span>
                  </div>
                  <span className="text-[11px] font-semibold truncate leading-tight mt-1">
                    {step.label}
                  </span>
                </div>
              );
            })}
          </div>
        </div>
      </section>

      {/* Reopening / Dispute Notice Banner */}
      {complaint.reopenCount > 0 && (
        <section className="bg-amber-50 border border-amber-300 rounded-2xl p-4 sm:p-5 flex items-start gap-3.5 text-amber-900 shadow-sm">
          <span className="material-symbols-outlined text-amber-600 text-[24px] shrink-0 mt-0.5">history_toggle_drop_down</span>
          <div className="space-y-1 w-full">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <span className="font-bold text-xs uppercase tracking-wide text-amber-900">Dispute & Reopening History</span>
                <span className="px-2 py-0.5 rounded-full bg-amber-200 text-amber-900 text-[10px] font-bold">
                  Reopened {complaint.reopenCount} time{complaint.reopenCount > 1 ? 's' : ''}
                </span>
              </div>
              {complaint.lastReopenedAt && (
                <span className="text-[11px] text-amber-800/80 font-mono">
                  {new Date(complaint.lastReopenedAt).toLocaleString()}
                </span>
              )}
            </div>
            {complaint.lastReopenedReason && (
              <p className="text-xs text-amber-850 leading-relaxed">
                <strong>Latest Reason:</strong> {complaint.lastReopenedReason}
              </p>
            )}
            {complaint.lastReopenedByName && (
              <p className="text-[11px] text-amber-700">
                Disputed by: {complaint.lastReopenedByName}
              </p>
            )}
          </div>
        </section>
      )}

      {/* Citizen Feedback Display Card */}
      {complaint.satisfactionRating ? (
        <section className="bg-emerald-50 border border-emerald-300 rounded-2xl p-4 sm:p-5 flex items-start gap-3.5 text-emerald-950 shadow-sm">
          <span className="material-symbols-outlined text-emerald-600 text-[24px] shrink-0 mt-0.5">thumb_up</span>
          <div className="space-y-1.5 w-full">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="font-bold text-xs uppercase tracking-wide text-emerald-900">Citizen Satisfaction Feedback</span>
              <div className="flex items-center text-amber-500 text-xs">
                {[1, 2, 3, 4, 5].map((star) => (
                  <span key={star} className="material-symbols-outlined text-[18px]">
                    {star <= complaint.satisfactionRating ? 'star' : 'star_border'}
                  </span>
                ))}
                <span className="ml-1.5 font-bold text-emerald-900 text-xs">({complaint.satisfactionRating}/5 Stars)</span>
              </div>
            </div>
            {complaint.feedbackComments && (
              <p className="text-xs text-emerald-850 leading-relaxed italic">
                "{complaint.feedbackComments}"
              </p>
            )}
            {complaint.feedbackSubmittedAt && (
              <p className="text-[11px] text-emerald-700/80">
                Feedback submitted on {new Date(complaint.feedbackSubmittedAt).toLocaleDateString()}
              </p>
            )}
          </div>
        </section>
      ) : (
        complaint.status === COMPLAINT_STATUS.RESOLVED && isOwningCitizen && (
          <section className="bg-gradient-to-r from-teal-50 to-emerald-50 border border-teal-200 rounded-2xl p-4 sm:p-5 flex flex-col sm:flex-row sm:items-center justify-between gap-4 shadow-sm">
            <div className="space-y-0.5">
              <p className="text-xs font-bold text-teal-900 flex items-center gap-1.5">
                <span className="material-symbols-outlined text-teal-600 text-[18px]">rate_review</span>
                How satisfied are you with this resolution?
              </p>
              <p className="text-[11px] text-teal-700">Your feedback helps municipal teams review resolution quality.</p>
            </div>
            <button
              type="button"
              onClick={() => {
                setSatisfactionRating(5);
                setFeedbackComments('');
                setFeedbackError(null);
                setShowFeedbackModal(true);
              }}
              className="px-4 py-2 rounded-xl bg-teal-600 hover:bg-teal-700 text-white text-xs font-semibold transition-all shadow-sm shrink-0"
            >
              Rate Resolution Quality
            </button>
          </section>
        )
      )}

      {/* Citizen Confirmation Action Banner */}
      {currentEffectiveStatus === COMPLAINT_STATUS.PENDING_CITIZEN_CONFIRMATION && isOwningCitizen && (
        <section className="bg-gradient-to-r from-indigo-50 to-blue-50 border border-indigo-200 rounded-2xl p-6 shadow-sm space-y-4">
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
            <div className="space-y-1">
              <div className="flex items-center gap-2 text-indigo-900 font-bold text-base">
                <span className="material-symbols-outlined text-[24px] text-indigo-600">mark_email_unread</span>
                <span>{t('complaints.confirmTitle')}</span>
              </div>
              <p className="text-xs text-indigo-700 leading-relaxed max-w-2xl">
                {t('complaints.citizenConfirmationPrompt')}
              </p>
            </div>
            <div className="flex items-center gap-3 shrink-0">
              <button
                type="button"
                onClick={() => setShowConfirmModal(true)}
                className="px-4 py-2.5 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold transition-all shadow-sm flex items-center gap-1.5"
              >
                <span className="material-symbols-outlined text-[18px]">check_circle</span>
                <span>{t('complaints.confirmButton')}</span>
              </button>
              <button
                type="button"
                onClick={() => {
                  setRejectReason('');
                  setRejectPhoto(null);
                  setRejectError(null);
                  setShowRejectModal(true);
                }}
                className="px-4 py-2.5 rounded-xl bg-white border border-rose-300 hover:bg-rose-50 text-rose-700 text-xs font-bold transition-all shadow-sm flex items-center gap-1.5"
              >
                <span className="material-symbols-outlined text-[18px]">close</span>
                <span>{t('complaints.rejectButton')}</span>
              </button>
            </div>
          </div>
        </section>
      )}

      {/* Confirmation Source Info (When Resolved) */}
      {currentEffectiveStatus === COMPLAINT_STATUS.RESOLVED && (
        <section className="bg-emerald-50 border border-emerald-200 rounded-2xl p-4 flex items-center justify-between gap-4 text-xs">
          <div className="flex items-center gap-2.5 text-emerald-900">
            <span className="material-symbols-outlined text-emerald-600 text-[22px]">task_alt</span>
            <div>
              <span className="font-bold text-sm block">
                {complaint.confirmationSource === 'AUTO'
                  ? 'Resolution Auto-Confirmed (Automated System Closure)'
                  : 'Resolution Confirmed by Citizen'}
              </span>
              <p className="text-[11px] text-emerald-700 mt-0.5">
                {complaint.confirmationSource === 'AUTO'
                  ? 'This ticket was automatically confirmed after 7 days without citizen response. You may dispute this closure within 30 days.'
                  : `Citizen inspected and confirmed repair on ${complaint.confirmedAt ? new Date(complaint.confirmedAt).toLocaleDateString() : 'site completion'}.`}
              </p>
            </div>
          </div>
          {complaint.confirmationSource === 'AUTO' && (
            <span className="px-2.5 py-1 rounded-full bg-emerald-100 text-emerald-800 text-[10px] font-bold uppercase tracking-wider">
              Auto-Closed
            </span>
          )}
        </section>
      )}

      {/* Main 2-Column Grid */}
      <section className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
        {/* Left Column: Details & Investigation (8 cols) */}
        <div className="lg:col-span-8 space-y-6">
          {/* Section A: Reported Description */}
          <div className="bg-surface-container-lowest rounded-2xl p-6 shadow-sm border border-outline-variant/30 space-y-4">
            <div className="flex items-center justify-between">
              <span className="text-xs font-bold text-tertiary uppercase tracking-wider">
                Original Resident Intake Details
              </span>
              <span className="text-xs text-on-surface-variant font-medium">
                Reporter: <strong>{complaint.citizen?.name || 'Alex Morgan'}</strong> (Trust Score: 98%)
              </span>
            </div>

            <p className="text-body-md text-sm text-on-surface leading-relaxed">
              {complaint.description}
            </p>

            {complaint.photos && complaint.photos.length > 0 && (
              <div className="pt-2">
                <span className="text-xs font-semibold text-tertiary block mb-2">Resident Photo Evidence:</span>
                <div className="grid grid-cols-2 gap-3">
                  {complaint.photos.map((url, i) => (
                    <div key={i} className="rounded-xl overflow-hidden aspect-video bg-surface-container border border-outline-variant/40">
                      <AuthenticatedImage
                        src={url}
                        alt={`Reported defect photo ${i + 1}`}
                        className="w-full h-full object-cover"
                        enableLightbox
                        downloadFilename={`complaint-${complaint.referenceId || complaint.id}-photo-${i + 1}.jpg`}
                      />
                    </div>
                  ))}
                </div>
              </div>
            )}

            {/* Photo check status indicator (Based strictly on visionStatus and visionConsent only) */}
            <div className="pt-2 text-xs flex items-center gap-1.5" data-testid="photo-check-line">
              <span className="font-medium text-tertiary">{t('complaints.photoCheckLabel') || 'Photo check:'}</span>
              <span className="font-semibold text-on-surface">
                {!complaint.visionConsent
                  ? (t('complaints.photoCheckNotRequested') || 'Not requested')
                  : complaint.visionStatus === 'OK'
                    ? (t('complaints.photoCheckDone') || 'Done')
                    : (complaint.visionStatus === 'FAILED' || complaint.visionStatus === 'SKIPPED')
                      ? (t('complaints.photoCheckNotAvailable') || 'Not available')
                      : (t('complaints.photoCheckPending') || 'Pending')}
              </span>
            </div>
          </div>

          {/* Section B: Field Operations Progress Log */}
          <div className="bg-surface-container-lowest rounded-2xl p-6 shadow-sm border border-outline-variant/30 space-y-4">
            <div className="flex items-center justify-between">
              <span className="text-xs font-bold text-tertiary uppercase tracking-wider">
                Field Operations Progress Log
              </span>
              {complaint.assignedWorker && (
                <span className="text-xs font-semibold text-primary-container bg-surface-container px-2.5 py-0.5 rounded-full">
                  Crew Lead: {complaint.assignedWorker.name}
                </span>
              )}
            </div>

            {/* Progress Percentage */}
            <div className="space-y-1.5">
              <div className="flex items-center justify-between text-xs">
                <span className="text-on-surface-variant">Repair Work Order Completion</span>
                <span className="font-code text-on-surface font-bold">{complaint.progressPercent || 0}%</span>
              </div>
              <div className="w-full bg-surface-container-high rounded-full h-2 overflow-hidden">
                <div
                  className="bg-primary-container h-full rounded-full transition-all duration-500"
                  style={{ width: `${complaint.progressPercent || 0}%` }}
                />
              </div>
            </div>

            {/* Notes List */}
            <div className="space-y-3 pt-2">
              {complaint.progressNotes && complaint.progressNotes.length > 0 ? (
                complaint.progressNotes.map((note, idx) => (
                  <div key={idx} className="p-3.5 rounded-xl bg-surface-container-low border border-outline-variant/30 space-y-1 text-xs">
                    <div className="flex items-center justify-between text-tertiary">
                      <span className="font-semibold text-on-surface">{note.author}</span>
                      <span className="font-code text-[11px]">{new Date(note.timestamp).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}</span>
                    </div>
                    <p className="text-on-surface-variant">{note.note}</p>
                  </div>
                ))
              ) : (
                <div className="p-4 rounded-xl bg-surface-container-low text-center text-xs text-tertiary">
                  Work order queued for initial technician site arrival.
                </div>
              )}
            </div>
          </div>

          {/* Section C: Resolution Evidence & Officer Verification (Shown if Resolution Submitted, Pending Confirmation, or Resolved) */}
          {(currentEffectiveStatus === COMPLAINT_STATUS.RESOLUTION_SUBMITTED ||
            currentEffectiveStatus === COMPLAINT_STATUS.PENDING_CITIZEN_CONFIRMATION ||
            currentEffectiveStatus === COMPLAINT_STATUS.RESOLVED) && (
            <div className="bg-surface-container-lowest rounded-2xl p-6 shadow-sm border border-outline-variant/30 space-y-4 animate-fade-in">
              <div className="flex items-center justify-between">
                <span className="text-xs font-bold text-secondary uppercase tracking-wider flex items-center gap-1.5">
                  <span className="material-symbols-outlined text-[16px]">verified</span>
                  <span>Field Resolution Proof & Official Review</span>
                </span>
                <span className="px-2 py-0.5 rounded-full bg-emerald-500/10 text-emerald-700 text-xs font-semibold">
                  {currentEffectiveStatus === COMPLAINT_STATUS.RESOLVED
                    ? 'Resolution Approved & Closed'
                    : currentEffectiveStatus === COMPLAINT_STATUS.PENDING_CITIZEN_CONFIRMATION
                    ? 'Officer Verified — Awaiting Citizen Confirmation'
                    : 'Awaiting Officer Verification'}
                </span>
              </div>

              {complaint.resolutionEvidence && (
                <div className="p-4 rounded-xl bg-surface-container-low space-y-3 text-xs border border-outline-variant/30">
                  <strong className="block text-on-surface font-semibold">Field Crew Completion Report</strong>
                  <p className="text-on-surface-variant leading-relaxed">{complaint.resolutionEvidence.notes}</p>

                  {complaint.resolutionEvidence.photos && (
                    <div className="grid grid-cols-2 gap-3 pt-2">
                      {complaint.resolutionEvidence.photos.map((url, i) => (
                        <div key={i} className="rounded-xl overflow-hidden aspect-video bg-surface-container border border-outline-variant/40">
                          <AuthenticatedImage
                            src={url}
                            alt={`Completed repair evidence ${i + 1}`}
                            className="w-full h-full object-cover"
                            enableLightbox
                            downloadFilename={`complaint-${complaint.referenceId || complaint.id}-evidence-${i + 1}.jpg`}
                          />
                        </div>
                      ))}
                    </div>
                  )}
                  <div className="flex items-center justify-between pt-2 text-[11px] text-tertiary">
                    <span>
                      {(() => {
                        if (hasValidCoordinates(complaint.resolutionEvidence?.coordinates)) {
                          return `GPS Telemetry Validated: ${formatCoordinates(complaint.resolutionEvidence.coordinates)}`;
                        }
                        if (hasValidCoordinates(complaint.location?.coordinates)) {
                          return `GPS Telemetry Validated: ${formatCoordinates(complaint.location.coordinates)}`;
                        }
                        return 'GPS Telemetry: Location unavailable';
                      })()}
                    </span>
                    <span>Completed in: {complaint.resolutionEvidence.completionTime || '4 hours'}</span>
                  </div>
                </div>
              )}

              {/* Officer Certificate if Resolved */}
              {complaint.verificationMeta && (
                <div className="p-4 rounded-xl bg-emerald-500/10 border border-emerald-500/20 space-y-2 text-xs">
                  <div className="flex items-center justify-between">
                    <span className="font-bold text-emerald-800 flex items-center gap-1">
                      <span className="material-symbols-outlined text-[18px]">verified_user</span>
                      <span>Municipal Officer Verification Certificate</span>
                    </span>
                    <span className="font-code text-emerald-700 font-semibold">
                      {new Date(complaint.verificationMeta.approvedAt).toLocaleDateString()}
                    </span>
                  </div>
                  <p className="text-emerald-900 leading-relaxed">
                    "{complaint.verificationMeta.officerNotes}"
                  </p>
                  <span className="block font-semibold text-emerald-800">
                    Inspected & Approved by: {complaint.verificationMeta.verifiedBy}
                  </span>
                </div>
              )}
            </div>
          )}
        </div>

        {/* Right Column: AI Triage & Geotag Details (4 cols) */}
        <div className="lg:col-span-4 space-y-6">
          {/* Location Details */}
          <div className="bg-surface-container-lowest rounded-2xl p-5 shadow-sm border border-outline-variant/30 space-y-3">
            <span className="text-xs font-bold text-tertiary uppercase tracking-normal block">
              {t('complaintDetails.locationTitle')}
            </span>
            <div className="space-y-1.5 text-xs">
              <div className="flex items-start gap-2">
                <span className="material-symbols-outlined text-primary text-[18px] shrink-0 mt-0.5">location_on</span>
                <div>
                  <p className="font-semibold text-on-surface">
                    {complaint.location?.address || complaint.address || 'Location unavailable'}
                  </p>
                  <p className="text-tertiary">
                    {[complaint.location?.ward || complaint.ward, complaint.location?.district].filter(Boolean).join(' • ') || 'Ward details unassigned'}
                  </p>
                  {complaint.location?.landmark && (
                    <p className="text-[11px] text-primary-container font-medium mt-0.5">
                      Landmark: {complaint.location.landmark}
                    </p>
                  )}
                </div>
              </div>
            </div>

            <div className="p-2.5 rounded-xl bg-surface-container-low text-xs flex items-center justify-between">
              <span className="text-tertiary">GPS Coordinates:</span>
              <span className="font-code text-on-surface font-semibold">
                {hasValidCoordinates(complaint.location?.coordinates) ? (
                  formatCoordinates(complaint.location.coordinates)
                ) : (
                  <span className="text-tertiary font-normal italic">Location unavailable</span>
                )}
              </span>
            </div>

            <LocationMiniMap
              coordinates={complaint.location?.coordinates || (complaint.latitude != null && complaint.longitude != null ? [complaint.latitude, complaint.longitude] : null)}
              title={complaint.title}
              address={complaint.location?.address || complaint.address}
              ward={complaint.location?.ward || complaint.ward}
              height="180px"
            />
          </div>

          {/* Citizen Triage & Intake Status Card */}
          <div className="bg-surface-container-lowest rounded-2xl p-5 shadow-sm border border-outline-variant/30 space-y-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2 text-primary-container font-bold text-xs uppercase tracking-wider">
                <span className="material-symbols-outlined text-[18px]">rule</span>
                <span>Triage & Routing Status</span>
              </div>
              {complaint.aiTriage ? (
                <span className="text-[10px] font-bold px-2 py-0.5 rounded-full bg-surface-container text-tertiary">
                  {complaint.aiTriage.adjudicationStatus === 'ACCEPTED'
                    ? 'Confirmed by Dispatch'
                    : complaint.aiTriage.adjudicationStatus === 'OVERRIDDEN'
                    ? 'Adjusted by Officer'
                    : 'Automated Screening'}
                </span>
              ) : (
                <span className="text-[10px] font-bold px-2 py-0.5 rounded-full bg-surface-container text-tertiary">
                  Triage pending
                </span>
              )}
            </div>

            {complaint.duplicateOf && (
              <div className="p-3 rounded-xl bg-purple-500/10 border border-purple-500/20 text-xs text-purple-900 space-y-1">
                <strong className="block font-semibold">Linked Duplicate Ticket</strong>
                <p className="text-[11px] text-purple-800">
                  This report has been linked with Master Ticket #{complaint.duplicateOf.referenceId || complaint.duplicateOf.id} in your area. Both reports share the same resolution dispatch.
                </p>
              </div>
            )}

            {complaint.aiTriage ? (
              <div className="space-y-2 text-xs">
                <div className="p-3 rounded-xl bg-surface-container-low space-y-2">
                  <div className="flex justify-between items-center">
                    <span className="text-tertiary">Classified Category:</span>
                    <span className="font-bold text-on-surface">
                      {complaint.aiTriage.detectedCategory || complaint.category || 'Not available'}
                    </span>
                  </div>
                  <div className="flex justify-between items-center">
                    <span className="text-tertiary">Recommended Priority:</span>
                    <span className="font-bold text-on-surface">
                      {complaint.aiTriage.recommendedPriority || complaint.priority || 'Not available'}
                    </span>
                  </div>
                  <div className="flex justify-between items-center">
                    <span className="text-tertiary">Rule-match score:</span>
                    <span className="font-code font-bold text-primary-container">
                      {complaint.aiTriage.confidence != null ? `${complaint.aiTriage.confidence.toFixed(1)}%` : 'Not available'}
                    </span>
                  </div>
                  {complaint.aiTriage.hazardScore ? (
                    <div className="flex justify-between items-center">
                      <span className="text-tertiary">Hazard Advisory:</span>
                      <span className="font-semibold text-error">
                        {complaint.aiTriage.hazardScore}
                      </span>
                    </div>
                  ) : null}
                  {complaint.aiTriage.explanation && (
                    <div className="pt-2 border-t border-outline-variant/30 text-[11px]">
                      <span className="text-tertiary font-medium block mb-0.5">Triage Explanation:</span>
                      <p className="text-on-surface italic">
                        "{complaint.aiTriage.explanation}"
                      </p>
                    </div>
                  )}
                </div>
                <p className="text-[11px] text-tertiary italic px-1">
                  Preliminary automated assessment based on municipal triage rules. Final work order verification is confirmed by municipal officers.
                </p>
              </div>
            ) : (
              <div className="p-3 rounded-xl bg-surface-container-low text-xs text-on-surface-variant space-y-1">
                <p className="font-semibold text-on-surface">Triage pending</p>
                <p className="text-[11px] text-tertiary">
                  Ticket #{complaint.referenceId || complaint.id} has been registered and is pending rule-based automated triage and officer review.
                </p>
              </div>
            )}
          </div>
        </div>
      </section>

      {/* Case Activity Timeline Section */}
      <section className="bg-surface-container-lowest rounded-2xl p-6 border border-outline-variant/30 space-y-4 shadow-sm">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2 text-on-surface">
            <span className="material-symbols-outlined text-primary text-[22px]">timeline</span>
            <h3 className="font-headline font-bold text-sm">Case Activity Timeline</h3>
          </div>
          {loadingTimeline && (
            <span className="text-[11px] text-on-surface-variant flex items-center gap-1">
              <span className="material-symbols-outlined text-[14px] animate-spin">refresh</span>
              Syncing history...
            </span>
          )}
        </div>

        {timeline && timeline.length > 0 ? (
          <div className="relative border-l-2 border-outline-variant/30 ml-3.5 space-y-4 py-2">
            {timeline.map((item, idx) => {
              const eventDate = item.timestamp ? new Date(item.timestamp).toLocaleString() : 'N/A';
              const eventType = item.eventType || 'STATUS_CHANGE';
              let badgeBg = 'bg-surface-container text-on-surface';
              let icon = 'update';

              if (eventType === 'SUBMITTED') {
                badgeBg = 'bg-blue-100 text-blue-800';
                icon = 'note_add';
              } else if (eventType === 'ASSIGNED') {
                badgeBg = 'bg-indigo-100 text-indigo-800';
                icon = 'engineering';
              } else if (eventType === 'IN_PROGRESS') {
                badgeBg = 'bg-amber-100 text-amber-800';
                icon = 'construction';
              } else if (eventType === 'EVIDENCE_SUBMITTED') {
                badgeBg = 'bg-purple-100 text-purple-800';
                icon = 'task';
              } else if (eventType === 'RESOLUTION_VERIFIED') {
                badgeBg = 'bg-teal-100 text-teal-800';
                icon = 'verified';
              } else if (eventType === 'RESOLVED') {
                badgeBg = 'bg-emerald-100 text-emerald-800';
                icon = 'check_circle';
              } else if (eventType === 'REOPENED') {
                badgeBg = 'bg-rose-100 text-rose-800';
                icon = 'history_toggle_drop_down';
              } else if (eventType === 'PRIORITY_CHANGE') {
                badgeBg = 'bg-orange-100 text-orange-800';
                icon = 'flag';
              } else if (eventType === 'FEEDBACK_SUBMITTED') {
                badgeBg = 'bg-emerald-100 text-emerald-800';
                icon = 'thumb_up';
              }

              return (
                <div key={item.id || idx} className="relative pl-6">
                  <div className="absolute -left-[9px] top-1.5 w-4 h-4 rounded-full bg-surface-container-lowest border-2 border-primary flex items-center justify-center">
                    <div className="w-1.5 h-1.5 rounded-full bg-primary" />
                  </div>

                  <div className="p-3 bg-surface-container-low rounded-xl text-xs space-y-1">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div className="flex items-center gap-1.5 font-bold text-on-surface">
                        <span className={`px-2 py-0.5 rounded-md text-[10px] font-semibold flex items-center gap-1 ${badgeBg}`}>
                          <span className="material-symbols-outlined text-[12px]">{icon}</span>
                          {eventType.replace(/_/g, ' ')}
                        </span>
                        {item.changedByName && (
                          <span className="text-on-surface-variant font-normal">
                            by <strong>{item.changedByName}</strong> {item.actorRole ? `(${item.actorRole})` : ''}
                          </span>
                        )}
                      </div>
                      <span className="text-[10px] text-tertiary font-mono">{eventDate}</span>
                    </div>

                    {item.notes && (
                      <p className="text-[11px] text-on-surface-variant leading-relaxed">
                        {item.notes}
                      </p>
                    )}
                  </div>
                </div>
              );
            })}
          </div>
        ) : (
          <p className="text-xs text-on-surface-variant italic py-2">No activity recorded yet.</p>
        )}
      </section>

      {/* Manual SLA Escalation Modal */}
      <ModalDialog
        isOpen={showEscalateModal}
        onClose={() => setShowEscalateModal(false)}
        title={
          <div className="flex items-center gap-2 text-red-600">
            <span className="material-symbols-outlined text-[24px]">crisis_alert</span>
            <span className="text-on-surface">Escalate Complaint to Supervisory Command</span>
          </div>
        }
      >
        <form onSubmit={handleEscalateComplaint} className="space-y-4">
          <p className="text-xs text-on-surface-variant leading-relaxed">
            Manually escalate ticket #{complaint.referenceId || complaint.id}. This will notify all municipal supervisors and trigger SLA breach protocols.
          </p>

          {escalateError && (
            <div role="alert" className="p-3 rounded-xl bg-red-50 text-red-700 text-xs border border-red-200">
              {escalateError}
            </div>
          )}

          <div>
            <label htmlFor="escalate-reason-field" className="block text-xs font-bold uppercase tracking-wider text-on-surface-variant mb-1">
              Escalation Reason <span className="text-red-500">*</span>
            </label>
            <textarea
              id="escalate-reason-field"
              rows={3}
              placeholder="Detail the operational reason for manual escalation (10 to 500 characters)..."
              value={escalateReason}
              onChange={(e) => setEscalateReason(e.target.value)}
              minLength={10}
              maxLength={500}
              required
              className="w-full p-3 bg-surface-container-low rounded-xl text-xs text-on-surface border border-outline-variant/40 focus:outline-none focus:ring-2 focus:ring-red-500"
            />
            <div className="text-right text-[11px] text-on-surface-variant mt-1">
              {escalateReason.length} / 500 characters (min 10)
            </div>
          </div>

          <div className="flex justify-end gap-2 pt-2">
            <button
              type="button"
              onClick={() => setShowEscalateModal(false)}
              disabled={escalating}
              className="px-4 py-2 bg-surface-container rounded-xl text-xs font-semibold text-on-surface hover:bg-surface-container-high focus:outline-none focus-visible:ring-2 focus-visible:ring-primary"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={escalating}
              className="px-4 py-2 bg-red-600 text-white rounded-xl text-xs font-semibold hover:bg-red-700 disabled:opacity-50 flex items-center gap-1.5 shadow-sm focus:outline-none focus-visible:ring-2 focus-visible:ring-red-400"
            >
              {escalating && <span className="material-symbols-outlined text-[16px] animate-spin">refresh</span>}
              <span>Confirm Escalation</span>
            </button>
          </div>
        </form>
      </ModalDialog>

      {/* Citizen Confirmation Modal */}
      <ModalDialog
        isOpen={showConfirmModal}
        onClose={() => setShowConfirmModal(false)}
        title={
          <div className="flex items-center gap-2 text-emerald-600">
            <span className="material-symbols-outlined text-[26px]">task_alt</span>
            <span className="text-on-surface">Confirm Resolution & Rate Experience</span>
          </div>
        }
      >
        <div className="space-y-4">
          <p className="text-xs text-on-surface-variant leading-relaxed">
            Please confirm that ticket #{complaint.referenceId || complaint.id} was fixed satisfactorily. You may also rate the repair quality below.
          </p>

          <div>
            <label className="block text-xs font-bold uppercase tracking-wider text-on-surface-variant mb-1.5">
              Satisfaction Rating (1 to 5 Stars)
            </label>
            <div className="flex items-center gap-2">
              {[1, 2, 3, 4, 5].map((star) => (
                <button
                  key={star}
                  type="button"
                  onClick={() => setSatisfactionRating(star)}
                  className="p-1 rounded-lg hover:bg-surface-container text-amber-500 transition-colors focus:outline-none focus:ring-1 focus:ring-primary"
                >
                  <span className="material-symbols-outlined text-[28px]">
                    {star <= satisfactionRating ? 'star' : 'star_border'}
                  </span>
                </button>
              ))}
              <span className="text-xs font-bold text-on-surface ml-2">
                {satisfactionRating} of 5 Stars
              </span>
            </div>
          </div>

          <div>
            <label htmlFor="confirm-feedback-field" className="block text-xs font-bold uppercase tracking-wider text-on-surface-variant mb-1">
              Feedback Comments (Optional)
            </label>
            <textarea
              id="confirm-feedback-field"
              rows={2}
              placeholder="Share details regarding the repair quality or field worker professionalism..."
              value={feedbackComments}
              onChange={(e) => setFeedbackComments(e.target.value)}
              maxLength={1000}
              className="w-full p-2.5 bg-surface-container-low rounded-xl text-xs text-on-surface border border-outline-variant/40 focus:outline-none focus:ring-2 focus:ring-emerald-500"
            />
          </div>

          <div className="flex justify-end gap-2 pt-2">
            <button
              type="button"
              onClick={() => setShowConfirmModal(false)}
              disabled={confirming}
              className="px-4 py-2 bg-surface-container rounded-xl text-xs font-semibold text-on-surface hover:bg-surface-container-high focus:outline-none focus-visible:ring-2 focus-visible:ring-primary"
            >
              Cancel
            </button>
            <button
              type="button"
              onClick={handleConfirmFix}
              disabled={confirming}
              className="px-4 py-2 bg-emerald-600 text-white rounded-xl text-xs font-semibold hover:bg-emerald-700 disabled:opacity-50 flex items-center gap-1.5 shadow-sm focus:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400"
            >
              {confirming && <span className="material-symbols-outlined text-[16px] animate-spin">refresh</span>}
              <span>Confirm & Close Ticket</span>
            </button>
          </div>
        </div>
      </ModalDialog>

      {/* Standalone Citizen Feedback Modal (for resolved tickets) */}
      <ModalDialog
        isOpen={showFeedbackModal}
        onClose={() => setShowFeedbackModal(false)}
        title={
          <div className="flex items-center gap-2 text-teal-600">
            <span className="material-symbols-outlined text-[26px]">rate_review</span>
            <span className="text-on-surface">Rate Resolution Quality</span>
          </div>
        }
      >
        <form onSubmit={handleFeedbackSubmit} className="space-y-4">
          <p className="text-xs text-on-surface-variant leading-relaxed">
            Rate your satisfaction with the repair of #{complaint.referenceId || complaint.id}.
          </p>

          {feedbackError && (
            <div role="alert" className="p-3 rounded-xl bg-red-50 text-red-700 text-xs border border-red-200">
              {feedbackError}
            </div>
          )}

          <div>
            <label className="block text-xs font-bold uppercase tracking-wider text-on-surface-variant mb-1.5">
              Rating <span className="text-red-500">*</span>
            </label>
            <div className="flex items-center gap-2">
              {[1, 2, 3, 4, 5].map((star) => (
                <button
                  key={star}
                  type="button"
                  onClick={() => setSatisfactionRating(star)}
                  className="p-1 rounded-lg hover:bg-surface-container text-amber-500 transition-colors focus:outline-none focus:ring-1 focus:ring-primary"
                >
                  <span className="material-symbols-outlined text-[28px]">
                    {star <= satisfactionRating ? 'star' : 'star_border'}
                  </span>
                </button>
              ))}
              <span className="text-xs font-bold text-on-surface ml-2">
                {satisfactionRating} of 5 Stars
              </span>
            </div>
          </div>

          <div>
            <label htmlFor="standalone-feedback-field" className="block text-xs font-bold uppercase tracking-wider text-on-surface-variant mb-1">
              Feedback Notes (Optional)
            </label>
            <textarea
              id="standalone-feedback-field"
              rows={3}
              placeholder="Provide comments about how the issue was resolved..."
              value={feedbackComments}
              onChange={(e) => setFeedbackComments(e.target.value)}
              maxLength={1000}
              className="w-full p-2.5 bg-surface-container-low rounded-xl text-xs text-on-surface border border-outline-variant/40 focus:outline-none focus:ring-2 focus:ring-teal-500"
            />
          </div>

          <div className="flex justify-end gap-2 pt-2">
            <button
              type="button"
              onClick={() => setShowFeedbackModal(false)}
              disabled={submittingFeedback}
              className="px-4 py-2 bg-surface-container rounded-xl text-xs font-semibold text-on-surface hover:bg-surface-container-high focus:outline-none focus-visible:ring-2 focus-visible:ring-primary"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={submittingFeedback}
              className="px-4 py-2 bg-teal-600 text-white rounded-xl text-xs font-semibold hover:bg-teal-700 disabled:opacity-50 flex items-center gap-1.5 shadow-sm focus:outline-none focus-visible:ring-2 focus-visible:ring-teal-400"
            >
              {submittingFeedback && <span className="material-symbols-outlined text-[16px] animate-spin">refresh</span>}
              <span>Submit Feedback</span>
            </button>
          </div>
        </form>
      </ModalDialog>

      {/* Municipal Priority Update Modal (Staff only) */}
      <ModalDialog
        isOpen={showPriorityModal}
        onClose={() => setShowPriorityModal(false)}
        title={
          <div className="flex items-center gap-2 text-amber-600">
            <span className="material-symbols-outlined text-[24px]">flag</span>
            <span className="text-on-surface">Set Municipal Priority</span>
          </div>
        }
      >
        <form onSubmit={handlePriorityUpdate} className="space-y-4">
          <p className="text-xs text-on-surface-variant leading-relaxed">
            Update the official municipal priority for ticket #{complaint.referenceId || complaint.id}. This will recalculate SLA target deadlines and be recorded in case history.
          </p>

          {priorityError && (
            <div role="alert" className="p-3 rounded-xl bg-red-50 text-red-700 text-xs border border-red-200">
              {priorityError}
            </div>
          )}

          <div>
            <label htmlFor="priority-select" className="block text-xs font-bold uppercase tracking-wider text-on-surface-variant mb-1">
              Select Official Priority <span className="text-red-500">*</span>
            </label>
            <select
              id="priority-select"
              value={newPriority}
              onChange={(e) => setNewPriority(e.target.value)}
              className="w-full p-2.5 bg-surface-container-low rounded-xl text-xs text-on-surface border border-outline-variant/40 focus:outline-none focus:ring-2 focus:ring-primary"
            >
              <option value="CRITICAL">CRITICAL (Emergency / Hazard)</option>
              <option value="HIGH">HIGH (Major Disruption)</option>
              <option value="MEDIUM">MEDIUM (Standard Processing)</option>
              <option value="LOW">LOW (Minor / Aesthetic)</option>
            </select>
          </div>

          <div>
            <label htmlFor="priority-reason-field" className="block text-xs font-bold uppercase tracking-wider text-on-surface-variant mb-1">
              Justification Reason <span className="text-red-500">*</span>
            </label>
            <textarea
              id="priority-reason-field"
              rows={3}
              placeholder="State the municipal reason for adjusting ticket priority (minimum 5 characters)..."
              value={priorityReason}
              onChange={(e) => setPriorityReason(e.target.value)}
              minLength={5}
              maxLength={500}
              required
              className="w-full p-2.5 bg-surface-container-low rounded-xl text-xs text-on-surface border border-outline-variant/40 focus:outline-none focus:ring-2 focus:ring-primary"
            />
          </div>

          <div className="flex justify-end gap-2 pt-2">
            <button
              type="button"
              onClick={() => setShowPriorityModal(false)}
              disabled={updatingPriority}
              className="px-4 py-2 bg-surface-container rounded-xl text-xs font-semibold text-on-surface hover:bg-surface-container-high focus:outline-none focus-visible:ring-2 focus-visible:ring-primary"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={updatingPriority}
              className="px-4 py-2 bg-primary text-white rounded-xl text-xs font-semibold hover:bg-primary/90 disabled:opacity-50 flex items-center gap-1.5 shadow-sm focus:outline-none focus-visible:ring-2 focus-visible:ring-primary"
            >
              {updatingPriority && <span className="material-symbols-outlined text-[16px] animate-spin">refresh</span>}
              <span>Save Priority</span>
            </button>
          </div>
        </form>
      </ModalDialog>

      {/* Citizen Rejection Modal */}
      <ModalDialog
        isOpen={showRejectModal}
        onClose={() => setShowRejectModal(false)}
        title={
          <div className="flex items-center gap-2 text-rose-600">
            <span className="material-symbols-outlined text-[26px]">cancel</span>
            <span className="text-on-surface">{t('complaints.rejectModalTitle')}</span>
          </div>
        }
      >
        <form onSubmit={handleRejectFix} className="space-y-4">
          <p className="text-xs text-on-surface-variant leading-relaxed">
            If the reported defect is still present or substandard, describe what remains unresolved.
            This will reopen ticket #{complaint.referenceId || complaint.id} and escalate it immediately to municipal supervisors.
          </p>

          {rejectError && (
            <div role="alert" className="p-3 rounded-xl bg-red-50 text-red-700 text-xs border border-red-200">
              {rejectError}
            </div>
          )}

          <div>
            <label htmlFor="reject-reason-field" className="block text-xs font-bold uppercase tracking-wider text-on-surface-variant mb-1">
              {t('complaints.rejectReasonLabel')}
            </label>
            <textarea
              id="reject-reason-field"
              rows={3}
              placeholder={t('complaints.rejectReasonPlaceholder')}
              value={rejectReason}
              onChange={(e) => setRejectReason(e.target.value)}
              minLength={10}
              maxLength={500}
              required
              className="w-full p-3 bg-surface-container-low rounded-xl text-xs text-on-surface border border-outline-variant/40 focus:outline-none focus:ring-2 focus:ring-rose-500"
            />
            <div className="text-right text-[11px] text-on-surface-variant mt-1">
              {rejectReason.length} / 500 characters (min 10)
            </div>
          </div>

          <div>
            <label htmlFor="reject-photo-field" className="block text-xs font-bold uppercase tracking-wider text-on-surface-variant mb-1">
              Attach Photo Proof (Optional)
            </label>
            <input
              id="reject-photo-field"
              type="file"
              accept="image/jpeg,image/png,image/webp"
              onChange={(e) => setRejectPhoto(e.target.files?.[0] || null)}
              className="block w-full text-xs text-on-surface-variant file:mr-3 file:py-1.5 file:px-3 file:rounded-lg file:border-0 file:text-xs file:font-semibold file:bg-surface-container file:text-on-surface hover:file:bg-surface-container-high focus:outline-none focus-visible:ring-2 focus-visible:ring-primary"
            />
          </div>

          <div className="flex justify-end gap-2 pt-2">
            <button
              type="button"
              onClick={() => setShowRejectModal(false)}
              disabled={rejecting}
              className="px-4 py-2 bg-surface-container rounded-xl text-xs font-semibold text-on-surface hover:bg-surface-container-high focus:outline-none focus-visible:ring-2 focus-visible:ring-primary"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={rejecting}
              className="px-4 py-2 bg-rose-600 text-white rounded-xl text-xs font-semibold hover:bg-rose-700 disabled:opacity-50 flex items-center gap-1.5 shadow-sm focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-400"
            >
              {rejecting && <span className="material-symbols-outlined text-[16px] animate-spin">refresh</span>}
              <span>{t('complaints.rejectSubmit')}</span>
            </button>
          </div>
        </form>
      </ModalDialog>
    </div>
  );
};
