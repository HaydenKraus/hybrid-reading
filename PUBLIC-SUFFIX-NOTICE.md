# Bundled Public Suffix List

- Official source: https://publicsuffix.org/list/public_suffix_list.dat
- Downloaded: 2026-12-08. The upstream VERSION and COMMIT are preserved in the resource header.
- Resource: `app/src/main/resources/public_suffix_list.dat`, unmodified UTF-8 upstream file.
- License: Mozilla Public License 2.0, https://mozilla.org/MPL/2.0/.
- Format and algorithm: https://github.com/publicsuffix/list/wiki/Format.

`SiteDomains` uses both ICANN and PRIVATE sections. This keeps independent sites such as
`first.github.io` and `second.github.io` separate when applying third-party filter rules.
Normal, wildcard and exception entries are normalized to ASCII IDN before comparison.
The list is bundled in the APK; the application does not download it or perform DNS queries.
Update this resource from the official source when preparing future application releases.
