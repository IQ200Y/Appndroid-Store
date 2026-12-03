package com.ios27.appstore.integrity

/**
 * Third-party Cloudflare/HTML scraper mirrors (APKMirror, LiteAPKs, HappyMod, Mobilism)
 * were pruned because they are gated by anti-bot challenges and unreliable HTML structures.
 *
 * Active download sources are handled via official/API providers:
 * - Google Play (`PlayDownloader`)
 * - APKPure direct CDN (`ApkDownloadRepository.resolveApkPure`)
 * - Aptoide REST API (`AptoideProvider` / `ApkDownloadRepository.resolveAptoide`)
 * - F-Droid / IzzyOnDroid JSON API (`FdroidProvider` / `ApkDownloadRepository.resolvePublicApi`)
 */
object PrunedMirrorScrapers
