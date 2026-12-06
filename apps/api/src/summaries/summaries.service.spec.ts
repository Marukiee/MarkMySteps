import { BadRequestException } from '@nestjs/common';
import { SummariesService } from './summaries.service';

function build() {
  const prisma = { tripSummary: { create: jest.fn(async () => ({ id: 's1', pages: [] })) } };
  const trips = { getForMember: jest.fn(async () => ({ id: 't1' })), getForEditor: jest.fn(async () => ({ id: 't1' })) };
  const service = new SummariesService(prisma as never, trips as never);
  return { service, prisma, trips };
}

const page = (buffer: Buffer, mimetype: string) => ({ buffer, mimetype, width: 1080, height: 1920 });
const data = { title: 'x', template: 'route', scopeLabel: '', spec: {} };

describe('SummariesService.create', () => {
  it('refuses an SVG page even when the upload calls it an image', async () => {
    const { service, prisma } = build();
    const svg = Buffer.from('<svg xmlns="http://www.w3.org/2000/svg"><script>alert(1)</script></svg>');
    await expect(service.create('t1', 'u1', data, [page(svg, 'image/svg+xml')])).rejects.toThrow(BadRequestException);
    expect(prisma.tripSummary.create).not.toHaveBeenCalled();
  });

  it('stores the type read from the bytes, not the one the upload claimed', async () => {
    const { service, prisma } = build();
    const png = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0]);
    await service.create('t1', 'u1', data, [page(png, 'image/x-made-up')]).catch(() => undefined);
    const arg = (prisma.tripSummary.create.mock.calls[0] as unknown as [{ data: { pages: { create: { mime: string }[] } } }])[0];
    expect(arg.data.pages.create[0]!.mime).toBe('image/png');
  });

  it('lets only travel companions make one: a guest is refused before anything is stored', async () => {
    const { service, prisma, trips } = build();
    trips.getForEditor.mockRejectedValueOnce(new Error('guests only look'));
    const png = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0]);
    await expect(service.create('t1', 'guest', data, [page(png, 'image/png')])).rejects.toThrow('guests only look');
    expect(prisma.tripSummary.create).not.toHaveBeenCalled();
  });
});
