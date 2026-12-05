import React, { useState, useEffect } from 'react';
import { Link } from 'react-router-dom';
import { useApp } from '../../context/AppContext';
import { adminService } from '../../services/adminService';
import { apiClient } from '../../services/apiClient';
import { downloadAuditLogsCsv } from '../../utils/csvExport';
import Breadcrumb from '../../components/common/Breadcrumb';

const PlatformActivityPage = () => {
  const { showToast } = useApp();
  const [exporting, setExporting] = useState(false);
  const [healthStatus, setHealthStatus] = useState({ status: 'CHECKING', latencyMs: null });
  const [summary, setSummary] = useState(null);
  const [analyticsSummary, setAnalyticsSummary] = useState(null);
  const [activeWorkersCount, setActiveWorkersCount] = useState(null);
  const [telemetryError, setTelemetryError] = useState(null);

  useEffect(() => {
    let isMounted = true;
    const fetchAllTelemetry = async () => {
      const start = performance.now();
      const [healthRes, summaryRes, analyticsRes, workersRes] = await Promise.allSettled([
        apiClient.checkHealth(),
        adminService.getDashboardSummary(),
        apiClient.admin.getMunicipalSummary(),
        adminService.getUsers({ role: 'WORKER', status: 'ACTIVE', size: 1 }),
      ]);

      const latency = Math.round(performance.now() - start);
      if (!isMounted) return;

      if (healthRes.status === 'fulfilled') {
        setHealthStatus({ status: healthRes.value?.status || 'UP', latencyMs: latency });
      } else {
        setHealthStatus({ status: 'UNAVAILABLE', latencyMs: latency });
      }

      const errors = [];
      if (summaryRes.status === 'fulfilled') {
        setSummary(summaryRes.value);
      } else {
        setSummary(null);
        errors.push(summaryRes.reason?.message || 'Summary unavailable');
      }

      if (analyticsRes.status === 'fulfilled') {
        setAnalyticsSummary(analyticsRes.value?.data || analyticsRes.value || null);
      } else {
        setAnalyticsSummary(null);
        errors.push(analyticsRes.reason?.message || 'Analytics unavailable');
      }

      if (workersRes.status === 'fulfilled') {
        setActiveWorkersCount(workersRes.value?.totalElements ?? 0);
      } else {
        setActiveWorkersCount(null);
      }

      setTelemetryError(errors.length > 0 ? errors[0] : null);
    };

    fetchAllTelemetry();
    const interval = setInterval(fetchAllTelemetry, 30000);
    return () => {
      isMounted = false;
      clearInterval(interval);
    };
  }, []);

  const totalComplaints = summary?.totalComplaints ?? analyticsSummary?.totalComplaints ?? null;
  const resolvedCount = summary?.complaintsByStatus
    ? (summary.complaintsByStatus.RESOLVED || 0) + (summary.complaintsByStatus.CLOSED || 0)
    : (analyticsSummary?.resolvedComplaints ?? null);
  const resolvedRate =
    totalComplaints !== null && resolvedCount !== null
      ? totalComplaints > 0
        ? Math.round((resolvedCount / totalComplaints) * 100)
        : 0
      : null;

  const handleExport = async () => {
    setExporting(true);
    try {
      // Fetch all audit log records from PostgreSQL backend through paginated queries
      const firstPage = await adminService.getAuditLogs({ page: 0, size: 100 });
      const allLogs = [...(firstPage?.content || [])];
      const totalPages = firstPage?.totalPages || 1;

      for (let p = 1; p < totalPages; p++) {
        const nextPage = await adminService.getAuditLogs({ page: p, size: 100 });
        if (nextPage?.content) {
          allLogs.push(...nextPage.content);
        }
      }

      if (allLogs.length === 0) {
        showToast('No audit logs available to export', 'info');
        return;
      }

      downloadAuditLogsCsv(allLogs);
      showToast(`Exported ${allLogs.length} audit records to CSV`, 'success');
    } catch (err) {
      console.error('Failed to export audit logs:', err);
      showToast(err?.message || 'Failed to export audit logs from database', 'error');
    } finally {
      setExporting(false);
    }
  };

  return (
    <div className="space-y-6">
      <Breadcrumb
        items={[
          { label: 'Admin Console', to: '/admin/dashboard' },
          { label: 'Platform Activity', to: '/admin/activity' },
        ]}
      />

      <div className="flex flex-col md:flex-row md:items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-[#18232F]">Platform Telemetry & System Activity</h1>
          <p className="text-sm text-[#667384]">
            Real-time infrastructure health, citizen engagement rates, and municipal throughput.
          </p>
        </div>
        <div className="flex items-center gap-3">
          <button
            onClick={handleExport}
            disabled={exporting}
            className="px-4 py-2 text-sm font-semibold text-[#18232F] bg-white border border-[#E2E7ED] rounded-lg hover:bg-slate-50 disabled:opacity-50 transition-colors flex items-center gap-1.5 shadow-sm"
          >
            <span className={`material-symbols-outlined text-[18px] text-[#667384] ${exporting ? 'animate-spin' : ''}`}>
              {exporting ? 'progress_activity' : 'download'}
            </span>
            {exporting ? 'Exporting...' : 'Export Audit Dump'}
          </button>
          <Link
            to="/admin/audit-logs"
            className="px-4 py-2 text-sm font-semibold text-white bg-[#137A70] rounded-lg hover:bg-[#0F625B] transition-colors flex items-center gap-1.5 shadow-sm"
          >
            <span className="material-symbols-outlined text-[18px]">history_edu</span>
            Audit Ledger
          </Link>
        </div>
      </div>

      {telemetryError && (
        <div role="alert" className="p-3.5 bg-red-50 border border-red-200 rounded-xl text-xs text-red-700 font-semibold">
          Some telemetry metrics could not be loaded: {telemetryError}
        </div>
      )}

      {/* KPI metrics */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-5">
        <div className="bg-white p-5 rounded-xl border border-[#E2E7ED] shadow-sm">
          <div className="flex items-center justify-between text-xs text-[#667384] font-medium">
            <span>Backend Health</span>
            <span className={`px-2 py-0.5 rounded text-[11px] font-semibold ${
              healthStatus.status === 'UP' ? 'text-emerald-700 bg-emerald-50' : 'text-amber-700 bg-amber-50'
            }`}>
              {healthStatus.status === 'UP' ? 'Live Connected' : healthStatus.status}
            </span>
          </div>
          <div className="text-2xl font-bold text-[#18232F] mt-2">
            {healthStatus.status === 'UP' ? 'Operational' : healthStatus.status === 'CHECKING' ? 'Checking...' : 'Unavailable'}
          </div>
          <p className="text-xs text-[#667384] mt-1">
            {healthStatus.latencyMs !== null ? `Response time: ${healthStatus.latencyMs}ms` : 'Probing /api/health'}
          </p>
        </div>

        <div className="bg-white p-5 rounded-xl border border-[#E2E7ED] shadow-sm">
          <div className="flex items-center justify-between text-xs text-[#667384] font-medium">
            <span>Rule-Based Triage</span>
            <span className="text-purple-700 bg-purple-50 px-2 py-0.5 rounded text-[11px] font-semibold">Active Engine</span>
          </div>
          <div className="text-2xl font-bold text-[#18232F] mt-2">
            {totalComplaints !== null ? `${totalComplaints} Indexed` : 'Unavailable'}
          </div>
          <p className="text-xs text-[#667384] mt-1">Live complaint records in PostgreSQL</p>
        </div>

        <div className="bg-white p-5 rounded-xl border border-[#E2E7ED] shadow-sm">
          <div className="flex items-center justify-between text-xs text-[#667384] font-medium">
            <span>Active Worker Telemetry</span>
            <span className="text-blue-700 bg-blue-50 px-2 py-0.5 rounded text-[11px] font-semibold">Live Directory</span>
          </div>
          <div className="text-2xl font-bold text-[#18232F] mt-2">
            {activeWorkersCount !== null ? `${activeWorkersCount} Active Crews` : 'Unavailable'}
          </div>
          <p className="text-xs text-[#667384] mt-1">Provisioned ACTIVE field accounts</p>
        </div>

        <div className="bg-white p-5 rounded-xl border border-[#E2E7ED] shadow-sm">
          <div className="flex items-center justify-between text-xs text-[#667384] font-medium">
            <span>Resolution Compliance</span>
            <span className="text-emerald-700 bg-emerald-50 px-2 py-0.5 rounded text-[11px] font-semibold">
              {resolvedRate !== null ? 'Live Metric' : 'Unavailable'}
            </span>
          </div>
          <div className="text-2xl font-bold text-[#18232F] mt-2">
            {resolvedRate !== null ? `${resolvedRate}% resolved` : 'Unavailable'}
          </div>
          <p className="text-xs text-[#667384] mt-1">
            {totalComplaints !== null && resolvedCount !== null
              ? `${resolvedCount} of ${totalComplaints} complaints`
              : 'Live aggregate unavailable'}
          </p>
        </div>
      </div>

      {/* Status Breakdown Visualization */}
      <div className="bg-white p-6 rounded-xl border border-[#E2E7ED] shadow-sm space-y-4">
        <div className="flex items-center justify-between">
          <h2 className="text-base font-bold text-[#18232F]">Live Complaint Status Distribution</h2>
          <span className="text-xs text-[#667384]">Real-time counts from /api/admin/dashboard/summary</span>
        </div>

        {summary?.complaintsByStatus ? (
          <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 pt-2">
            {Object.entries(summary.complaintsByStatus).map(([statusKey, countVal]) => (
              <div key={statusKey} className="p-3 rounded-lg border border-[#E2E7ED] bg-slate-50/50">
                <div className="text-[11px] font-semibold text-[#667384]">{statusKey}</div>
                <div className="text-xl font-bold text-[#18232F] mt-1">{countVal ?? 0}</div>
              </div>
            ))}
          </div>
        ) : (
          <div className="p-6 text-center text-xs text-[#667384] border border-dashed border-[#E2E7ED] rounded-lg">
            Live status distribution is unavailable.
          </div>
        )}
      </div>
    </div>
  );
};

export default PlatformActivityPage;
