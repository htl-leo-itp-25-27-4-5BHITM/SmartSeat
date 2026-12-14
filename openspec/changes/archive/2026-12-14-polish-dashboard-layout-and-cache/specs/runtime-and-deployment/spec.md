# Spec Delta

## ADDED Requirements

### Requirement: Frontend freshness across releases
SmartSeat SHALL serve the current public page, dashboard and their first-party scripts and styles on normal reload after a successful release. It SHALL require browsers to check for changes before reusing HTML and unversioned scripts or styles. Refreshing frontend assets SHALL preserve valid sessions and SHALL NOT require clearing cookies, browser storage or cache.

#### Scenario: Reload with cached assets after an upgrade
- **WHEN** a browser has visited both pages under this policy and reloads each page normally after a release changes the HTML, scripts and styles at the same origin
- **THEN** the public page at both / and /index.html and the dashboard at /dashboard.html use the current release's HTML and all updated local scripts and styles
- **AND** neither a hard refresh nor manual deletion of site data is required

#### Scenario: Normal reload with a valid login
- **WHEN** a signed-in administrator reloads the dashboard while the server session remains valid
- **THEN** the dashboard stays usable without signing in again and protected history keeps its private no-store policy

#### Scenario: Invalid session during an upgrade
- **WHEN** a browser loads the current dashboard with a session the server no longer recognizes
- **THEN** the existing authentication flow requests login and no protected history is exposed from the cache
