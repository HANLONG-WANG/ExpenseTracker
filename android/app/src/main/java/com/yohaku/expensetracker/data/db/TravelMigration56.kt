package com.yohaku.expensetracker.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_55_56 = object : Migration(55,56) {
    override fun migrate(db:SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `trip` (`bookId` TEXT NOT NULL, `activityId` TEXT NOT NULL, `tripUuid` TEXT NOT NULL, `enabled` INTEGER NOT NULL, `revision` INTEGER NOT NULL, `planRev` INTEGER NOT NULL, `reviewedStart` TEXT NOT NULL, `reviewedEnd` TEXT NOT NULL, `defaultZone` TEXT NOT NULL, `budgetBasis` TEXT NOT NULL, `defaultMode` TEXT NOT NULL, `startTime` TEXT, `stayMinutes` INTEGER, `walkLimit` INTEGER, `walkPreference` TEXT NOT NULL, `coverKind` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`bookId`, `activityId`), FOREIGN KEY(`bookId`, `activityId`) REFERENCES `activities`(`bookId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION )")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_trip_bookId_tripUuid` ON `trip` (`bookId`, `tripUuid`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trip_bookId_enabled_activityId` ON `trip` (`bookId`, `enabled`, `activityId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `travel_city` (`bookId` TEXT NOT NULL, `id` TEXT NOT NULL, `uid` TEXT NOT NULL, `name` TEXT NOT NULL, `country` TEXT NOT NULL, `region` TEXT NOT NULL, `zoneId` TEXT NOT NULL, `aliases` TEXT NOT NULL, `source` TEXT NOT NULL, `sourceCityKey` TEXT, `latE7` INTEGER, `lngE7` INTEGER, `coordSource` TEXT, `coordLicense` TEXT, `coordVersion` TEXT, `coordUses` TEXT NOT NULL, `attribution` TEXT, `verifiedAt` INTEGER, `rev` INTEGER NOT NULL, PRIMARY KEY(`bookId`, `id`), FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_travel_city_bookId_source_sourceCityKey` ON `travel_city` (`bookId`, `source`, `sourceCityKey`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_travel_city_bookId_uid` ON `travel_city` (`bookId`, `uid`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_travel_city_bookId_country_region_name` ON `travel_city` (`bookId`, `country`, `region`, `name`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `trip_destination` (`bookId` TEXT NOT NULL, `activityId` TEXT NOT NULL, `cityId` TEXT NOT NULL, `position` INTEGER NOT NULL, `id` TEXT NOT NULL, `uid` TEXT NOT NULL, `rev` INTEGER NOT NULL, PRIMARY KEY(`bookId`, `activityId`, `id`), FOREIGN KEY(`bookId`, `activityId`) REFERENCES `trip`(`bookId`, `activityId`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`bookId`, `cityId`) REFERENCES `travel_city`(`bookId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION )")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_trip_destination_bookId_activityId_position` ON `trip_destination` (`bookId`, `activityId`, `position`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_trip_destination_bookId_activityId_uid` ON `trip_destination` (`bookId`, `activityId`, `uid`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trip_destination_bookId_cityId_activityId` ON `trip_destination` (`bookId`, `cityId`, `activityId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `trip_member` (`bookId` TEXT NOT NULL, `activityId` TEXT NOT NULL, `identityKey` TEXT NOT NULL, `position` INTEGER NOT NULL, `kind` TEXT NOT NULL, `friendId` TEXT, `active` INTEGER NOT NULL, `id` TEXT NOT NULL, `uid` TEXT NOT NULL, `alias` TEXT, `rev` INTEGER NOT NULL, PRIMARY KEY(`bookId`, `activityId`, `id`), FOREIGN KEY(`bookId`, `activityId`) REFERENCES `trip`(`bookId`, `activityId`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`bookId`, `friendId`) REFERENCES `friends`(`bookId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION )")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_trip_member_bookId_activityId_identityKey` ON `trip_member` (`bookId`, `activityId`, `identityKey`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_trip_member_bookId_activityId_uid` ON `trip_member` (`bookId`, `activityId`, `uid`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_trip_member_bookId_activityId_friendId` ON `trip_member` (`bookId`, `activityId`, `friendId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trip_member_bookId_friendId_activityId` ON `trip_member` (`bookId`, `friendId`, `activityId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `trip_day` (`bookId` TEXT NOT NULL, `activityId` TEXT NOT NULL, `date` TEXT NOT NULL, `zoneId` TEXT NOT NULL, `destinationId` TEXT, `held` INTEGER NOT NULL, `id` TEXT NOT NULL, `uid` TEXT NOT NULL, `rev` INTEGER NOT NULL, PRIMARY KEY(`bookId`, `activityId`, `id`), FOREIGN KEY(`bookId`, `activityId`) REFERENCES `trip`(`bookId`, `activityId`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`bookId`, `activityId`, `destinationId`) REFERENCES `trip_destination`(`bookId`, `activityId`, `id`) ON UPDATE NO ACTION ON DELETE NO ACTION )")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_trip_day_bookId_activityId_date` ON `trip_day` (`bookId`, `activityId`, `date`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_trip_day_bookId_activityId_uid` ON `trip_day` (`bookId`, `activityId`, `uid`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trip_day_bookId_activityId_destinationId` ON `trip_day` (`bookId`, `activityId`, `destinationId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `trip_home` (`bookId` TEXT NOT NULL, `selectedActivityId` TEXT NOT NULL, `mode` TEXT NOT NULL, `rev` INTEGER NOT NULL, PRIMARY KEY(`bookId`), FOREIGN KEY(`bookId`, `selectedActivityId`) REFERENCES `trip`(`bookId`, `activityId`) ON UPDATE NO ACTION ON DELETE CASCADE )")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trip_home_bookId_selectedActivityId` ON `trip_home` (`bookId`, `selectedActivityId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `known_missing_file` (`bookId` TEXT NOT NULL, `fileId` TEXT NOT NULL, `path` TEXT NOT NULL, `size` INTEGER NOT NULL, `checksum` TEXT NOT NULL, `reason` TEXT NOT NULL, `confirmedAt` INTEGER NOT NULL, PRIMARY KEY(`bookId`, `fileId`), FOREIGN KEY(`bookId`, `fileId`) REFERENCES `file_blobs`(`bookId`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
        // A pending activity edit (including an inverse) must show the new local consequences.
        db.execSQL("""UPDATE command_plans SET confirmationJson=NULL, normalizedJson=NULL,
            executionContextJson=NULL, checksJson='[]', selectionRevision=selectionRevision+1
            WHERE status='PENDING' AND confirmationJson IS NOT NULL""")
    }
}
