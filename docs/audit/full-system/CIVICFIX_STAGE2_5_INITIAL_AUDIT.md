# CivicFix Stage 2.5 — Initial Inspection & Audit

**Date:** 2026-12-07  
**Workspace:** `C:\Users\harsh\Downloads\stitch_civicfix_ai_platform_design` (`main` @ `470d3b8` + Stage 2.4/2.5 local repairs)

## Findings from Complete Codebase Inspection
1. **Google Auth Auto-Registration Gap:** `FirebaseAuthService.java` and `FirebaseAuthenticationFilter.java` previously auto-provisioned a `CITIZEN` account for any unknown Firebase email; Stage 2.5 requires Google Sign-In to be strictly **LOGIN-ONLY**.
2. **Google Sign-In on Enrollment Page:** `RegisterPage.jsx` still exposed `"Continue with Google"`, `handleGoogleSignInClick`, `handleGoogleRedirectResult`, and `accounts.google.com/gsi/client`.
3. **Citizen Map Navigation:** `CitizenLayout.jsx` lacked a `"My Civic Map"` navigation item linking to `/citizen/map`.
4. **Route Planner:** `CivicNavigationPanel.jsx` lacked a **Swap locations** control between Start Location and Destination.
5. **Worker Sidebar & PageSpeed:** `WorkerLayout.jsx` and PageSpeed optimizations were previously upgraded and verified; re-checked in Stage 2.5 regression.
