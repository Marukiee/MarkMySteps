import { imageTypeOf } from '../common/image-type';
import {
  BadRequestException,
  Body,
  Controller,
  Delete,
  Get,
  HttpCode,
  HttpStatus,
  Param,
  ParseUUIDPipe,
  Patch,
  Post,
  Query,
  Res,
  UploadedFile,
  UseGuards,
  UseInterceptors,
} from '@nestjs/common';
import { FileInterceptor } from '@nestjs/platform-express';
import { Throttle } from '@nestjs/throttler';
import type { Response as ExpressResponse } from 'express';
import type { JwtPayload } from '../auth/auth.service';
import { CurrentUser } from '../auth/decorators/current-user.decorator';
import { JwtAuthGuard } from '../auth/guards/jwt-auth.guard';
import { ChangePasswordDto, DeleteAccountDto, UpdateProfileDto } from './dto/profile.dto';
import { PublicUser, TravelStats, UserSuggestion, UsersService } from './users.service';

@Controller('users')
@UseGuards(JwtAuthGuard)
export class UsersController {
  constructor(private readonly users: UsersService) {}

  @Get('me')
  me(@CurrentUser() user: JwtPayload): Promise<PublicUser> {
    return this.users.getById(user.sub);
  }

  @Patch('me')
  updateProfile(@CurrentUser() user: JwtPayload, @Body() dto: UpdateProfileDto): Promise<PublicUser> {
    return this.users.updateProfile(user.sub, dto.displayName, dto.username);
  }

  @Post('me/password')
  @HttpCode(HttpStatus.NO_CONTENT)
  @Throttle({ default: { ttl: 60_000, limit: 5 } })
  async changePassword(
    @CurrentUser() user: JwtPayload,
    @Body() dto: ChangePasswordDto,
  ): Promise<void> {
    await this.users.changePassword(user.sub, dto.currentPassword, dto.newPassword);
  }

  /** Your own account and everything only yours, gone for good (the bottom of the account page). */
  @Post('me/delete')
  @HttpCode(HttpStatus.NO_CONTENT)
  @Throttle({ default: { ttl: 60_000, limit: 5 } })
  async deleteMe(@CurrentUser() user: JwtPayload, @Body() dto: DeleteAccountDto): Promise<void> {
    await this.users.deleteOwnAccount(user.sub, dto.password);
  }

  /** Avatar upload: small images only; client resizes before sending. */
  @Post('me/avatar')
  @HttpCode(HttpStatus.NO_CONTENT)
  @UseInterceptors(FileInterceptor('file', { limits: { fileSize: 2 * 1024 * 1024 } }))
  async uploadAvatar(
    @CurrentUser() user: JwtPayload,
    @UploadedFile() file?: Express.Multer.File,
  ): Promise<void> {
    // The type comes from the bytes, not from the upload's own claim.
    const mime = file ? imageTypeOf(file.buffer) : null;
    if (!file || !mime) {
      throw new BadRequestException('Upload an image as multipart field "file"');
    }
    await this.users.setAvatar(user.sub, file.buffer, mime);
  }

  @Delete('me/avatar')
  @HttpCode(HttpStatus.NO_CONTENT)
  async removeAvatar(@CurrentUser() user: JwtPayload): Promise<void> {
    await this.users.removeAvatar(user.sub);
  }

  /**
   * Whether a username is free, so the settings field can say so while it is
   * typed. Usernames can already be found through `suggestions`, so this tells
   * nobody anything new. Declared above `:id/avatar` so the literal path wins.
   */
  @Get('username-available')
  @Throttle({ default: { ttl: 60_000, limit: 60 } })
  async usernameAvailable(
    @CurrentUser() user: JwtPayload,
    @Query('name') name?: string,
  ): Promise<{ available: boolean }> {
    return { available: await this.users.usernameAvailable(user.sub, name ?? '') };
  }

  /** Type-ahead for the "add someone" fields. Declared above `:id/avatar` so
   *  the literal path always wins. */
  @Get('suggestions')
  suggestions(
    @CurrentUser() user: JwtPayload,
    @Query('q') q?: string,
    @Query('limit') limit?: string,
  ): Promise<UserSuggestion[]> {
    // The tick-a-list picker shows a page of people, not the handful a
    // type-ahead needs; clamped so the query stays cheap either way.
    const take = Math.min(Math.max(Number(limit) || 6, 1), 40);
    return this.users.suggestUsers(user.sub, q ?? '', take);
  }

  @Get(':id/avatar')
  async avatar(
    @Param('id', ParseUUIDPipe) id: string,
    @Res() res: ExpressResponse,
  ): Promise<void> {
    const { buffer, mime } = await this.users.getAvatar(id);
    res.setHeader('Content-Type', mime);
    res.setHeader('Cache-Control', 'private, max-age=3600');
    res.end(buffer);
  }

  /**
   * A traveller's numbers. Your own, or someone you actually travel with —
   * the service refuses anyone else.
   */
  @Get(':id/stats')
  stats(
    @CurrentUser() user: JwtPayload,
    @Param('id', ParseUUIDPipe) id: string,
  ): Promise<TravelStats> {
    return this.users.travelStats(user.sub, id);
  }

  @Get('friends')
  friends(
    @CurrentUser() user: JwtPayload,
  ): Promise<{ id: string; username: string; displayName: string; sharedTrips: number }[]> {
    return this.users.listFriends(user.sub);
  }
}
