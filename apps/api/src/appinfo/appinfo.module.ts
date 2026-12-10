import { Module } from '@nestjs/common';
import { AppInfoController } from './appinfo.controller';
import { WellKnownController } from './wellknown.controller';

@Module({
  controllers: [AppInfoController, WellKnownController],
})
export class AppInfoModule {}
