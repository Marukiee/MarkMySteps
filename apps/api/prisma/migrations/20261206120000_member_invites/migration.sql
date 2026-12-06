-- Being put on somebody else's trip is an invitation until you accept it.
-- Existing memberships stay as they are (accepted); only new invitations start pending.

-- AlterTable
ALTER TABLE "trip_members" ADD COLUMN "pending" BOOLEAN NOT NULL DEFAULT false;
