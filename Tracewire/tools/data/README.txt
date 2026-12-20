TRACEWIRE OFFLINE DATA - HOW TO REFRESH IT
==========================================

The app carries three data files in app/src/main/assets/:
  geo.bin       country and network owner for every IPv4/IPv6 address
  trackers.tsv  which company is behind a domain, and what kind (ads, analytics...)
  world.bin     country outlines for the map

To rebuild them (monthly is plenty):
  1. git clone --depth 1 https://github.com/sapics/ip-location-db
     (uses server-country/ and origin-asn/ - public domain, PDDL 1.0)
  2. Download https://raw.githubusercontent.com/AdguardTeam/companiesdb/main/dist/trackers.json
     and .../dist/companies.json   (CC BY-SA 4.0)
  3. Get countries-50m.json from the npm package world-atlas (Natural Earth, public domain)
     (the map rarely needs rebuilding)
  4. pip install pycountry
  5. python3 build.py ip-location-db trackers.json companies.json countries-50m.json out 20261123
     (the last value is the version: today's date as yyyymmdd)
  6. Copy out/* into app/src/main/assets/ and raise the app version, or publish them
     for in-app updates (see "LIST UPDATES" in the handover notes).

Tracewire's own labels for big companies are in overrides.tsv (tab separated:
domain, company, category). Categories: A advertising, N analytics, S social,
M media, C delivery network/hosting, V app service.
