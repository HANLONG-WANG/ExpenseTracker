package com.yohaku.expensetracker.data.travel

import com.yohaku.expensetracker.data.db.YohakuDatabase
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.flow.first

internal suspend fun YohakuDatabase.verifyTravel() {
    val dao=travelDao()
    for(book in dao().books().first()) {
        for(row in exchangeDao().history(book.id).first()){
            if(row.state=="EXPORTED")readCommandDocument<ExportBaseline>(row.payload)
            else if(row.state=="PURGED")require(row.payload.isEmpty()&&row.title.isEmpty())
            else{
                require(row.state in setOf("APPLIED","UNDONE"))
                if(row.state=="APPLIED")row.batch() else require(row.payload.isEmpty())
                if(row.state=="APPLIED"&&row.mode!="LIBRARY")require(dao.trip(book.id,row.activity)?.tripUuid==row.target)
            }
        }
        for(job in cloudDao().tasks(book.id).first().filter{it.task.purpose=="travel"}){
            val id=job.task.localId
            val submission=requireNotNull(exchangeDao().latest(id))
            val c=submission.auth().context
            require(c.digestValue()==c.contextDigest&&c.book_id==book.id&&c.trip?.tripUuid==submission.target)
            if(submission.status=="SUBMITTED"){
                val seal=commandJson.decodeFromString<TravelSeal>(requireNotNull(submission.sealed))
                require(seal.inputSetHash==submission.inputHash&&seal.inputRevision==submission.revision)
                val files=job.transfers.map{TravelFileIdentity(requireNotNull(it.fileId),it.name,it.size,it.sha256)}.sortedBy{it.fileId}
                seal.validate(SealRequest(submission.submissionId,submission.previous,seal.inputRevision,files),requireNotNull(job.task.taskId))
            }
            for(receipt in exchangeDao().results(id).first()){
                val result=receipt.answer()
                require(result.plan_id==receipt.planId&&result.book_id==book.id&&result.submissionId==receipt.submissionId&&
                    receipt.sha==com.yohaku.expensetracker.data.command.sha256(readCommandJson(receipt.data)))
                receipt.selection()
            }
        }
        dao.cities(book.id).first().forEach { it.validate() }
        dao.templates(book.id).first().forEach{row->row.items().forEach{it.validate();require(!it.done && it.due==null && it.order==null)}}
        for(root in dao.observeTrips(book.id).first()) {
            val (b,a)=root
            dao.preparation(b,a)?.read()?.validate()
            val activity=dao().activity(b,a)!!
            require(!root.enabled || (root.reviewedStart==activity.startDate && root.reviewedEnd==activity.endDate))
            val members=dao.members(b,a)
            require(members.single{it.kind=="ME"}.active && members.all{
                it.kind in setOf("ME","GUEST","FRIEND") && (it.kind=="FRIEND")== (it.friendId!=null)
            })
            require(members.filter{it.active}.mapNotNull{it.friendId}.toSet()==dao().participants(b,a).map{it.friendId}.toSet())
            val days=dao.days(b,a)
            require(days.count{!it.held}.toLong()==TravelDates(root.reviewedStart,root.reviewedEnd).days)
            days.forEach { checkZone(it.zoneId);require(it.held==(it.date !in root.reviewedStart..root.reviewedEnd));java.time.LocalDate.parse(it.date) }
            TripDetails(root,emptyList(),members,days).settings().validate(b)
            val plans=planDao()
            val editions=plans.editions(b,a)
            require(root.baseline in setOf("PENDING","UNAVAILABLE","CANDIDATE","EFFECTIVE"))
            require((root.baselineId!=null)==(root.baseline in setOf("EFFECTIVE","CANDIDATE")))
            root.baselineId?.let{id->require(editions.any{it.id==id && it.reason in setOf("NAMED","DEPARTURE")})}
            for(e in editions){
                val stored=plans.load(b,a,e.id)
                val plan=stored.decode(checkHashes=true)
                plan.validatePlan()
                val writer=PlanWriter(root,e.id)
                writer.write(plan)
                require(writer.refs.distinctBy{Triple(it.owner,it.relation,it.target)}.toSet()==plans.refs(b,a,e.id).toSet())
                if(e.id==CURRENT){
                    workingRelations(root,plan,true)
                    require(plan.days.map{it.date}==days.filterNot{it.held}.map{it.date})
                    require(plan.selected.all{(group,id)->editions.any{it.id==id && it.groupId==group}})
                }
            }
        }
    }

    val sql=openHelper.readableDatabase
    sql.query("SELECT payload FROM travel_place_detail").use{c->while(c.moveToNext())planJson.decodeFromString<PlaceExtra>(c.getString(0))}
    fun reject(query:String) {
        sql.query(query+" LIMIT 1").use{require(!it.moveToFirst()){"旅行资料关联不完整 / 旅行資料の関連が不完全です"}}
    }
    reject("""SELECT 1 FROM travel_listing WHERE (activeId IS NULL)!=(activePlace IS NULL) OR activeId!=externalId OR activePlace!=placeId OR generation<1""")
    reject("""SELECT 1 FROM activity_refund r LEFT JOIN settlements s ON s.bookId=r.bookId AND s.eventId=r.eventId
        WHERE r.eventId IS NOT NULL AND (s.originalEventId IS NOT r.originalEventId OR
        (r.status='CONFIRMED' AND r.method!='LEGACY' AND (
          r.amountMinor IS NOT (SELECT sum(minor) FROM activity_refund_share x WHERE x.bookId=r.bookId AND x.refundId=r.id)
          OR r.baseMinor IS NOT (SELECT sum(baseMinor) FROM activity_refund_share x WHERE x.bookId=r.bookId AND x.refundId=r.id))))""")
    reject("""SELECT 1 FROM activity_split s WHERE
        (s.tripId IS NOT NULL AND s.tripId!=s.activityId) OR s.amountMinor<=0 OR
        s.amountMinor IS NOT (SELECT sum(minor) FROM activity_split_share p WHERE p.bookId=s.bookId AND p.splitId=s.id) OR
        s.baseMinor IS NOT (SELECT sum(baseMinor) FROM activity_split_share p WHERE p.bookId=s.bookId AND p.splitId=s.id) OR
        (s.eventId IS NOT NULL AND EXISTS (SELECT 1 FROM treats t WHERE t.bookId=s.bookId AND t.eventId=s.eventId))""")
    reject("""SELECT 1 FROM activity_refund WHERE
        (originalEventId IS NOT NULL)+(treatId IS NOT NULL)+(splitId IS NOT NULL)!=1 OR
        (eventId IS NOT NULL AND originalEventId IS NULL) OR (status='CONFIRMED' AND sequence IS NULL)""")
    reject("""SELECT 1 FROM trip_payment WHERE (eventId IS NOT NULL)+(treatId IS NOT NULL)+(splitId IS NOT NULL)!=1 OR
        (state IN ('VALID','REVIEW'))!=(activeKey IS NOT NULL)""")
    reject("""SELECT 1 FROM trip_allocation a JOIN trip_payment p ON p.bookId=a.bookId AND p.id=a.paymentId
        WHERE a.activityId!=p.activityId OR a.allocation NOT IN ('PLAN','AUTO','MANUAL') OR a.originalMinor<=0 OR a.orderMinor<=0 OR a.claimMinor NOT BETWEEN 0 AND a.orderMinor""")
    reject("""SELECT 1 FROM trip_reference r JOIN travel_asset a ON r.bookId=a.bookId AND r.assetId=a.id
        WHERE (a.activityId IS NOT r.activityId AND NOT (a.activityId IS NULL AND r.relation='PHOTO')) OR a.kind='COVER'""")
    reject("""SELECT 1 FROM travel_place p LEFT JOIN travel_place_revision r ON
        p.bookId=r.bookId AND p.id=r.placeId AND p.currentRevisionId=r.id WHERE r.id IS NULL OR p.state NOT IN ('SAVED','REFERENCE','ARCHIVED')""")
    reject("""SELECT 1 FROM travel_place_alias a JOIN travel_place p ON p.bookId=a.bookId AND p.id=a.oldId
        WHERE p.state!='ARCHIVED' OR EXISTS(SELECT 1 FROM travel_place_alias b WHERE b.bookId=a.bookId AND b.oldId=a.canonicalId)
        OR EXISTS(SELECT 1 FROM travel_listing l WHERE l.bookId=a.bookId AND l.activePlace=a.oldId)
        OR EXISTS(SELECT 1 FROM trip_favorite f WHERE f.bookId=a.bookId AND f.placeId=a.oldId)
        OR EXISTS(SELECT 1 FROM travel_place_merchant m WHERE m.bookId=a.bookId AND m.placeId=a.oldId)""")
    reject("""SELECT 1 FROM travel_place_merchant l LEFT JOIN merchant_locations m ON l.bookId=m.bookId AND l.locationId=m.id
        WHERE (l.locationId IS NOT NULL AND (m.merchantId!=l.merchantId OR l.matchKey!='L:'||l.locationId))
        OR (l.locationId IS NULL AND l.matchKey!='M:'||l.merchantId)""")
    reject("""SELECT 1 FROM trip_visit WHERE scope!=coalesce(activityId,'')""")
    reject("""SELECT 1 FROM travel_tag WHERE scope!=coalesce(activityId,'') OR kind NOT IN ('TAG','GROUP')""")
    reject("""SELECT 1 FROM travel_asset WHERE (fileId IS NULL)=(text IS NULL) OR
        (kind='COVER' AND (activityId IS NULL OR mime NOT LIKE 'image/%'))""")
    reject("""SELECT 1 FROM trip t WHERE coverKind='PHOTO' AND
        (SELECT COUNT(*) FROM travel_asset a WHERE a.bookId=t.bookId AND a.activityId=t.activityId AND a.kind='COVER')!=1""")
    reject("""SELECT 1 FROM trip_home h JOIN trip t ON h.bookId=t.bookId AND h.selectedActivityId=t.activityId
        WHERE t.enabled=0 OR h.mode NOT IN ('NORMAL','TRAVEL')""")
    for(book in dao().books().first()) {
        val places=placeDao()
        for(item in places.library(book.id).first()){
            item.place.preference.validate()
            for(revision in places.revisions(book.id,item.place.id).first()) {
                revision.fields.validate()
                val sources=places.sources(book.id,revision.id)
                require(sources.map{it.fieldPath}.toSet()==revision.fields.values().keys)
                for(f in sources)require(Use.BACKUP in TravelProjection.grant(f.origin) &&
                    "BACKUP" in f.uses.split(',') && f.attribution.isNotBlank() && f.licenseVersion.isNotBlank())
            }
            for(v in places.visits(book.id,item.place.id).first()){
                // A personal visit without a city may use the device's fixed UTC offset.
                if(v.activityId==null && v.cityId==null)java.time.ZoneId.of(v.zoneId) else checkZone(v.zoneId)
                java.time.LocalDate.parse(v.date)
            }
        }
        val trips=dao.observeTrips(book.id).first()
        for(a in trips.map{it.activityId}+listOf(null)){
            if(a!=null)places.favorites(book.id,a).first().forEach{it.preference.validate()}
            places.assets(book.id,a).first().forEach{asset->
                require(Use.BACKUP in TravelProjection.grant(asset.origin) && "BACKUP" in asset.uses.split(',') && asset.attribution.isNotBlank())
                asset.date?.let{java.time.LocalDate.parse(it)}
            }
        }
    }
}
