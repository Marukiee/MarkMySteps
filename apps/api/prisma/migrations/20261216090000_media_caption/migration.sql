-- A short story with one photo, shown in the viewer. Nullable: most photos have none.

-- AlterTable
ALTER TABLE "media_refs" ADD COLUMN "caption" TEXT;
