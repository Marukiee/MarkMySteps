import { WellKnownController } from './wellknown.controller';

describe('WellKnownController', () => {
  const env = { ...process.env };
  afterEach(() => {
    process.env = { ...env };
  });

  it('claims no app until the owner names one', () => {
    delete process.env.ANDROID_CERT_SHA256;
    delete process.env.APPLE_APP_ID;
    const c = new WellKnownController();
    expect(c.assetLinks()).toEqual([]);
    expect(c.appleAppSiteAssociation()).toEqual({ applinks: { details: [] } });
  });

  it('lists the release key and the iPhone app from the env', () => {
    const fp = Array.from({ length: 32 }, () => 'ab').join(':');
    process.env.ANDROID_CERT_SHA256 = `${fp}, not-a-fingerprint`;
    process.env.APPLE_APP_ID = 'TEAM123456.nl.markmaaktmedia.markmysteps.next';
    const c = new WellKnownController();
    const [link] = c.assetLinks();
    expect(link!.target.package_name).toBe('nl.markmaaktmedia.markmysteps.next');
    expect(link!.target.sha256_cert_fingerprints).toEqual([fp.toUpperCase()]);
    expect(c.appleAppSiteAssociation().applinks.details[0]!.appIDs).toEqual([
      'TEAM123456.nl.markmaaktmedia.markmysteps.next',
    ]);
  });
});
