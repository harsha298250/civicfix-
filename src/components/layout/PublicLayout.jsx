import React, { useState } from 'react';
import { Outlet, Link, useNavigate, useLocation } from 'react-router-dom';
import { useApp } from '../../context/AppContext';
import { useTranslation } from '../../context/LanguageContext';
import LanguageToggle from '../common/LanguageToggle';
import ThemeToggle from '../common/ThemeToggle';
import InstallPwaButton from '../common/InstallPwaButton';
import SkipToContent from '../common/SkipToContent';

export const PublicLayout = () => {
  const navigate = useNavigate();
  const location = useLocation();
  const { toast } = useApp();
  const { t } = useTranslation();
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);

  // Smooth scroll to section if on landing page, or navigate to /#section if on another page
  const handleNavClick = (sectionId, e) => {
    if (e) e.preventDefault();
    setMobileMenuOpen(false);

    if (location.pathname === '/') {
      const el = document.getElementById(sectionId);
      if (el) {
        el.scrollIntoView({ behavior: 'smooth', block: 'start' });
        window.history.pushState(null, '', `#${sectionId}`);
      }
    } else {
      navigate(`/#${sectionId}`);
    }
  };

  return (
    <div className="min-h-screen flex flex-col bg-surface font-sans text-on-surface overflow-x-hidden">
      <SkipToContent />
      {/* Toast Notification */}
      {toast && (
        <div className="fixed top-4 right-4 z-50 bg-[#151D26] text-white px-4 py-3 rounded-xl shadow-xl flex items-center gap-3 border border-secondary/30 animate-fade-in">
          <span className="material-symbols-outlined text-secondary text-[20px]">info</span>
          <span className="text-body-sm font-medium">{toast.message}</span>
        </div>
      )}

      {/* Top Navigation Bar matching Stitch Public Landing Page */}
      <header className="sticky top-0 z-40 w-full max-w-full overflow-x-clip bg-surface-container-lowest/90 backdrop-blur-md shadow-sm transition-all border-b border-outline-variant/30">
        <div className="max-w-7xl mx-auto px-2 sm:px-6 h-16 flex items-center justify-between gap-1 sm:gap-2 min-w-0">
          {/* Logo + Brand */}
          <Link to="/" className="flex items-center gap-1.5 sm:gap-2 min-w-0 shrink-0">
            <div className="w-7 h-7 sm:w-9 sm:h-9 shrink-0 rounded-xl bg-primary-container text-on-primary flex items-center justify-center shadow-sm">
              <span className="material-symbols-outlined text-[16px] sm:text-[20px]">share_location</span>
            </div>
            <span className="font-title text-title text-on-surface tracking-tight font-bold text-sm sm:text-lg whitespace-nowrap">CivicFix</span>
          </Link>

          {/* Center Desktop Nav Links */}
          <nav className="hidden lg:flex items-center gap-5 text-on-surface-variant font-label-md text-label-md whitespace-nowrap">
            <button
              type="button"
              onClick={(e) => handleNavClick('how-it-works', e)}
              className="hover:text-primary transition-colors font-medium text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-primary rounded"
            >
              {t('nav.howItWorks')}
            </button>
            <button
              type="button"
              onClick={(e) => handleNavClick('features', e)}
              className="hover:text-primary transition-colors font-medium text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-primary rounded"
            >
              {t('nav.features')}
            </button>
            <Link to="/map" className="hover:text-primary transition-colors flex items-center gap-1 font-medium focus:outline-none focus-visible:ring-2 focus-visible:ring-primary rounded">
              <span className="material-symbols-outlined text-[16px]">map</span>
              <span>{t('nav.liveCityMap')}</span>
            </Link>
            <button
              type="button"
              onClick={(e) => handleNavClick('impact', e)}
              className="hover:text-primary transition-colors font-medium text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-primary rounded"
            >
              {t('nav.impact')}
            </button>
          </nav>

          {/* Action Buttons */}
          <div className="flex items-center gap-1 sm:gap-2 shrink-0 min-w-0">
            <div className="hidden md:inline-flex">
              <InstallPwaButton />
            </div>
            <ThemeToggle />
            <LanguageToggle />

            <Link
              to="/login"
              className="hidden md:inline-flex items-center justify-center h-9 px-3 lg:px-4 rounded-lg font-label-md text-label-md text-on-surface hover:bg-surface-container transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-primary whitespace-nowrap"
            >
              {t('auth.signInButton')}
            </Link>
            <Link
              to="/citizen/complaints/new"
              className="hidden lg:inline-flex items-center gap-1.5 bg-primary-container text-white hover:bg-primary h-9 px-3 lg:px-4 rounded-lg font-label-md text-xs sm:text-label-md shadow-sm transition-all hover:shadow focus:outline-none focus-visible:ring-2 focus-visible:ring-offset-2 focus-visible:ring-primary whitespace-nowrap shrink-0"
              aria-label={t('citizenDashboard.reportNewDefect')}
            >
              <span className="material-symbols-outlined text-[18px]">add_location_alt</span>
              <span className="hidden sm:inline">{t('citizenDashboard.reportNewDefect')}</span>
            </Link>
            <button
              type="button"
              onClick={() => setMobileMenuOpen(!mobileMenuOpen)}
              aria-expanded={mobileMenuOpen}
              className="lg:hidden min-w-[36px] min-h-[36px] flex items-center justify-center rounded-lg text-on-surface-variant hover:bg-surface-container focus:outline-none focus-visible:ring-2 focus-visible:ring-primary"
              aria-label={t('accessibility.toggleNavigation')}
            >
              <span className="material-symbols-outlined text-[24px]">
                {mobileMenuOpen ? 'close' : 'menu'}
              </span>
            </button>
          </div>
        </div>

        {/* Mobile dropdown */}
        {mobileMenuOpen && (
          <div className="lg:hidden bg-surface-container-lowest border-b border-outline-variant/40 px-4 py-3 flex flex-col gap-2 animate-fade-in text-sm">
            <button
              type="button"
              onClick={(e) => handleNavClick('how-it-works', e)}
              className="py-2 text-left text-on-surface font-medium hover:text-primary"
            >
              {t('nav.howItWorks')}
            </button>
            <button
              type="button"
              onClick={(e) => handleNavClick('features', e)}
              className="py-2 text-left text-on-surface font-medium hover:text-primary"
            >
              {t('nav.features')}
            </button>
            <Link
              to="/map"
              onClick={() => setMobileMenuOpen(false)}
              className="py-2 text-primary font-medium flex items-center gap-1.5"
            >
              <span className="material-symbols-outlined text-[18px]">map</span>
              <span>{t('nav.liveCityMap')}</span>
            </Link>
            <button
              type="button"
              onClick={(e) => handleNavClick('impact', e)}
              className="py-2 text-left text-on-surface font-medium hover:text-primary"
            >
              {t('nav.impact')}
            </button>
            <div className="border-t border-outline-variant/30 my-1" />
            <Link to="/login" onClick={() => setMobileMenuOpen(false)} className="py-2 text-on-surface font-medium">{t('auth.signInButton')}</Link>
            <Link to="/register" onClick={() => setMobileMenuOpen(false)} className="py-2 text-primary font-medium">{t('auth.registerLink')}</Link>
          </div>
        )}
      </header>

      {/* Main Outlet */}
      <main id="main-content" tabIndex="-1" className="flex-1 w-full focus:outline-none">
        <Outlet />
      </main>

      {/* Public Footer */}
      <footer className="w-full bg-[#151D26] text-white py-12 border-t border-[#2D3748]">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 grid grid-cols-1 md:grid-cols-4 gap-8">
          <div className="space-y-3">
            <div className="flex items-center gap-2">
              <div className="w-7 h-7 rounded-lg bg-primary-container flex items-center justify-center text-white">
                <span className="material-symbols-outlined text-[16px]">domain</span>
              </div>
              <span className="font-bold text-lg">CivicFix</span>
            </div>
            <p className="text-sm text-gray-400">
              {t('footer.tagline')}
            </p>
            <div className="flex items-center gap-2 text-xs text-emerald-400">
              <span className="w-2 h-2 rounded-full bg-emerald-400 animate-pulse" />
              <span>{t('footer.systemsOnline')}</span>
            </div>
          </div>
          <div>
            <h2 className="font-semibold text-sm uppercase tracking-wider text-gray-300 mb-3">{t('footer.publicPortals')}</h2>
            <ul className="space-y-2 text-sm text-gray-400">
              <li><Link to="/citizen/complaints/new" className="hover:text-white transition-colors">{t('footer.reportCivicIssue')}</Link></li>
              <li><Link to="/login" className="hover:text-white transition-colors">{t('footer.unifiedLogin')}</Link></li>
              <li><Link to="/register" className="hover:text-white transition-colors">{t('footer.citizenRegistration')}</Link></li>
              <li><Link to="/forgot-password" className="hover:text-white transition-colors">{t('footer.accountRecovery')}</Link></li>
            </ul>
          </div>
          <div>
            <h2 className="font-semibold text-sm uppercase tracking-wider text-gray-300 mb-3">{t('footer.workspaces')}</h2>
            <ul className="space-y-2 text-sm text-gray-400">
              <li><Link to="/citizen/dashboard" className="hover:text-white transition-colors">{t('footer.citizenDashboard')}</Link></li>
              <li><Link to="/officer/dashboard" className="hover:text-white transition-colors">{t('footer.officerCommand')}</Link></li>
              <li><Link to="/worker/dashboard" className="hover:text-white transition-colors">{t('footer.fieldCrewCompanion')}</Link></li>
              <li><Link to="/admin/dashboard" className="hover:text-white transition-colors">{t('footer.adminGovernance')}</Link></li>
            </ul>
          </div>
          <div>
            <h2 className="font-semibold text-sm uppercase tracking-wider text-gray-300 mb-3">{t('footer.legalCompliance')}</h2>
            <ul className="space-y-2 text-sm text-gray-400">
              <li><Link to="/legal/terms" className="hover:text-white transition-colors">{t('footer.termsOfService')}</Link></li>
              <li><Link to="/legal/privacy" className="hover:text-white transition-colors">{t('footer.privacyPolicy')}</Link></li>
              <li><Link to="/map" className="hover:text-white transition-colors">{t('footer.publicMap')}</Link></li>
              <li className="flex items-center gap-1.5 pt-1 text-xs text-gray-400">
                <span className="material-symbols-outlined text-[16px] text-teal-300">shield</span>
                <span>{t('footer.dataIsolated')}</span>
              </li>
            </ul>
          </div>
        </div>
        <div className="max-w-7xl mx-auto px-4 sm:px-6 pt-8 mt-8 border-t border-gray-800 text-xs text-slate-300 flex flex-col sm:flex-row items-center justify-between gap-4">
          <span>{t('footer.copyright')}</span>
          <span>{t('footer.designedWith')}</span>
        </div>
      </footer>

    </div>
  );
};

export default PublicLayout;
