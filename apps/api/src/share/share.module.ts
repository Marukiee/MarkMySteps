import { Module } from '@nestjs/common';
import { CommentsModule } from '../comments/comments.module';
import { ReactionsModule } from '../reactions/reactions.module';
import { ImmichModule } from '../immich/immich.module';
import { StopsModule } from '../stops/stops.module';
import { TrackingModule } from '../tracking/tracking.module';
import { TripsModule } from '../trips/trips.module';
import { ShareManagementController, SharePublicController } from './share.controller';
import { ShareService } from './share.service';

@Module({
  imports: [TripsModule, CommentsModule, ReactionsModule, TrackingModule, StopsModule, ImmichModule],
  controllers: [ShareManagementController, SharePublicController],
  providers: [ShareService],
  // The weather and place relay lets share-link visitors through on their token.
  exports: [ShareService],
})
export class ShareModule {}
