package com.yohaku.expensetracker.data.travel

import com.yohaku.expensetracker.data.db.YohakuDatabase
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.flow.first

internal suspend fun YohakuDatabase.verifyTravel() {
    val dao=travelDao()
    for(book in dao().books().first()) {
        dao.cities(book.id).first().forEach { it.validate() }
        for(root in dao.observeTrips(book.id).first()) {
            val (b,a)=root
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
    fun reject(query:String) {
        sql.query(query+" LIMIT 1").use{require(!it.moveToFirst()){"旅行资料关联不完整 / 旅行資料の関連が不完全です"}}
    }
    reject("""SELECT 1 FROM trip_reference r JOIN travel_asset a ON r.bookId=a.bookId AND r.assetId=a.id
        WHERE (a.activityId IS NOT r.activityId AND NOT (a.activityId IS NULL AND r.relation='PHOTO')) OR a.kind='COVER'""")
    reject("""SELECT 1 FROM travel_place p LEFT JOIN travel_place_revision r ON
        p.bookId=r.bookId AND p.id=r.placeId AND p.currentRevisionId=r.id WHERE r.id IS NULL OR p.state NOT IN ('SAVED','REFERENCE','ARCHIVED')""")
    reject("""SELECT 1 FROM travel_place_merchant l LEFT JOIN merchant_locations m ON l.bookId=m.bookId AND l.locationId=m.id
        WHERE (l.locationId IS NOT NULL AND (m.merchantId!=l.merchantId OR l.matchKey!='L:'||l.locationId))
        OR (l.locationId IS NULL AND l.matchKey!='M:'||l.merchantId)""")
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
                checkZone(v.zoneId)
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
