import { Module } from '@nestjs/common';
import { ShareModule } from '../share/share.module';
import { ProxyController } from './proxy.controller';
import { ProxyService } from './proxy.service';

@Module({
  imports: [ShareModule],
  controllers: [ProxyController],
  providers: [ProxyService],
})
export class ProxyModule {}
