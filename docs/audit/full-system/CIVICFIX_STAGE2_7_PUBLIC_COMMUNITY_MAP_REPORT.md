# CIVICFIX STAGE 2.7 — PUBLIC COMMUNITY MAP REPORT

**Date:** 2026-12-08  
**Workspace:** `C:\Users\harsh\Downloads\stitch_civicfix_ai_platform_design`

## 1. Community-Wide Public Map Architecture
- **Shared Public Feed (`GET /api/complaints/public/map`):**
  - `ComplaintRepository.findAllForPublicMap` and `findAllForPublicMapByStatus` return all non-deleted (`@SQLRestriction("deleted_at IS NULL")`) publicly eligible complaints across all citizens, wards, and lifecycle statuses (bounded up to `500`), including records without coordinates.
  - `ComplaintService.getPublicMapComplaints` no longer suppresses civic coordinates when ward/grid count `< 5`.
  - `PublicMapComplaintResponse.fromEntity` preserves civic coordinates (`scale=4`, `~11m`) with `locationSuppressed=false` and sets `locationUnavailable=true` (`latitude=null, longitude=null`) when genuinely missing coordinates.
- **Privacy Guarantee:**
  - `PublicMapComplaintResponse` strictly omits `title`, `referenceId`, `description`, `address`, `citizen`, `citizenId`, `citizenPhone`, `citizenEmail`, `internalNotes`, `assignedOfficer`, `assignedWorker`, and `evidence`.
- **Frontend Synchronization (`CitizenIssueMapPage.jsx`, `PublicMapPage.jsx`, `complaintService.js`):**
  - `CitizenIssueMapPage.jsx` defaults to `Community Map` (`PUBLIC`) and provides `My Complaints (N)` (`MY`) as an explicit personal filter tab.
  - Both `/map` and `/citizen/map` report exact mapped vs location-unavailable counts (`3 mapped · 1 location unavailable`) and synchronize filters (`category`, `status`, `district`, `search`) across list and map.

## 2. Verification
- Backend `PublicMapPrivacyTest` (`4/4` PASS), Frontend `stage27PublicMapAndPrivacy.test.js` (`4/4` PASS), and Chrome Multi-Citizen E2E (`Citizen A`, `Citizen B`, unauthenticated `/map`).
