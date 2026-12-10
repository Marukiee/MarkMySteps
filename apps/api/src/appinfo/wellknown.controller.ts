import { Controller, Get, Header } from '@nestjs/common';

/** The Android store build that may open this server's links, unless the env names another (the Dev build is .next). */
const DEFAULT_ANDROID_PACKAGE = 'nl.markmaaktmedia.markmysteps';

/**
 * Which apps may open this server's share and trip links straight away (Android App Links, iOS Universal
 * Links). nginx serves these under /.well-known/. Both are built from the env, so a server only claims an app
 * whose signing details its owner put there:
 *
 *   ANDROID_CERT_SHA256  the release key's SHA-256 fingerprint(s), comma separated (AA:BB:...)
 *   ANDROID_PACKAGE      optional, the app's package name
 *   APPLE_APP_ID         TEAMID.bundle.id of the iPhone app
 *
 * Without them the files say "no app", and a link simply opens the share page (or Android asks which app).
 */
@Controller('well-known')
export class WellKnownController {
  @Get('assetlinks.json')
  assetLinks() {
    const fingerprints = (process.env.ANDROID_CERT_SHA256 ?? '')
      .split(',')
      .map((f) => f.trim().toUpperCase())
      .filter((f) => /^([0-9A-F]{2}:){31}[0-9A-F]{2}$/.test(f));
    if (fingerprints.length === 0) return [];
    return [
      {
        relation: ['delegate_permission/common.handle_all_urls'],
        target: {
          namespace: 'android_app',
          package_name: process.env.ANDROID_PACKAGE?.trim() || DEFAULT_ANDROID_PACKAGE,
          sha256_cert_fingerprints: fingerprints,
        },
      },
    ];
  }

  @Get('apple-app-site-association')
  @Header('Content-Type', 'application/json')
  appleAppSiteAssociation() {
    const appId = process.env.APPLE_APP_ID?.trim();
    return {
      applinks: {
        details: appId ? [{ appIDs: [appId], components: [{ '/': '/s/*' }, { '/': '/trips/*' }] }] : [],
      },
    };
  }
}
