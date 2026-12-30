package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class ActivityParticipantTest {
    @Test fun leavingKeepsEveryDifferenceAndJoiningAgainRestoresTheChoice() {
        val day="2026-10-10"
        fun share(treat:String,friend:String?,minor:Long)=TreatAllocationEntity("b",treat,friend?:"ME",friend,minor,minor)
        val all=listOf("a","c").mapIndexed{i,id->ActivityParticipantEntity("b","trip",id,i)}
        val s=BookSnapshot(BookEntity("b","生活","JPY","2026-10-01"),emptyList(),emptyList(),
            listOf(EventEntity("b","dinner","EXPENSE","bank","food",100,"JPY",100,day,"","")),emptyList(),null,
            activities=listOf(ActivityEntity("b","trip","旅行",day,day,null)),friends=listOf(FriendEntity("b","a","A"),FriendEntity("b","c","C")),participants=all,
            treats=listOf(TreatEntity("b","mine","trip","dinner",null,100,"JPY",100,day,"","EQUAL","{}"),
                TreatEntity("b","theirs","trip",null,"a",300,"JPY",300,day,"午饭","EQUAL","{}")),
            allocations=listOf(share("mine",null,34),share("mine","a",33),share("mine","c",33),share("theirs",null,150),share("theirs","a",150)))
        val left=s.copy(participants=all.filter{it.friendId!="a"})
        assertEquals(s.friendBalances("trip").toSet(),left.friendBalances("trip").toSet())
        assertEquals(2,left.sharedTreats("trip","a").size)
        assertEquals(listOf("c"),left.treatFriends("trip").map{it.id})
        assertEquals(setOf("a","c"),left.treatFriends("trip","mine").map{it.id}.toSet())
        assertEquals(s.friendBalances("trip"),left.copy(participants=all).friendBalances("trip"))
        assertEquals(listOf("a","c"),left.copy(participants=all).treatFriends("trip").map{it.id})
        // The form's live preview gives what saving would give: the friend pays 600 for two, so 300 more is carried for me.
        val before=s.friendBalances("trip").first{it.friend.id=="a"}.difference
        val input=OtherTreatInput("trip","a",Money(Currency.JPY,600),Money(Currency.JPY,600),day,"晚饭",listOf("a"),TreatSplitMode.AMOUNTS,mapOf("ME" to "300","a" to "300"))
        assertEquals(before-300,s.previewTreatBalances(input).first{it.friend.id=="a"}.difference)
        assertEquals(listOf(100L,101L),treatPortions(Money(Currency.JPY,201),listOf("ME","a"),TreatSplitMode.PERCENT,mapOf("ME" to "50","a" to "50","__tail" to "a")))
        assertThrows(IllegalArgumentException::class.java){treatPortions(Money(Currency.JPY,600),listOf("ME","a"),TreatSplitMode.AMOUNTS,mapOf("ME" to "300","a" to "200"))}
    }
    /** a, b joined in this order; a has since left and joined again, so the member order is now b, a. */
    private fun rejoined(treat:TreatEntity,shares:Map<String,Long>):BookSnapshot {
        val day="2026-10-10"
        return BookSnapshot(BookEntity("b","生活","JPY","2026-10-01"),emptyList(),emptyList(),emptyList(),emptyList(),null,
            activities=listOf(ActivityEntity("b","trip","旅行",day,day,null)),friends=listOf(FriendEntity("b","a","A"),FriendEntity("b","b","B")),
            participants=listOf(ActivityParticipantEntity("b","trip","b",1),ActivityParticipantEntity("b","trip","a",2)),treats=listOf(treat),
            allocations=shares.map{(key,minor)->TreatAllocationEntity("b",treat.id,key,key.takeIf{it!="ME"},minor,minor)})
    }
    @Test fun editingARecordedTreatKeepsWhoTookTheOddYen() {
        val even=TreatEntity("b","t","trip",null,"a",101,"JPY",101,"2026-10-10","午饭","EQUAL","{}")
        val shares=mapOf("ME" to 34L,"a" to 34L,"b" to 33L)
        for(s in listOf(rejoined(even,shares),rejoined(even,shares).let{it.copy(participants=it.participants.filter{p->p.friendId=="b"})})) {
            val keys=listOf("ME")+s.treatFriends("trip","t").map{it.id}
            assertEquals(shares,keys.zip(s.treatShares("t",Money(Currency.JPY,101),keys,TreatSplitMode.EQUAL,emptyMap())).toMap())
            // A new total is split again, and the odd yen still goes to a before b.
            assertEquals(mapOf("ME" to 35L,"a" to 35L,"b" to 34L),keys.zip(s.treatShares("t",Money(Currency.JPY,104),keys,TreatSplitMode.EQUAL,emptyMap())).toMap())
        }
        // b paid 101 on a percentage split that left the odd yen to b, the last one at the time.
        val weights=mapOf("ME" to "50","a" to "25","b" to "25")
        val percent=rejoined(even.copy(payerFriendId="b",mode="PERCENT",weightsJson="""{"ME":"50","a":"25","b":"25"}"""),mapOf("ME" to 50L,"a" to 25L,"b" to 26L))
        val keys=listOf("ME")+percent.treatFriends("trip","t").map{it.id}
        assertEquals(mapOf("ME" to 51L,"a" to 25L,"b" to 27L),keys.zip(percent.treatShares("t",Money(Currency.JPY,103),keys,TreatSplitMode.PERCENT,weights)).toMap())
        // Renaming it moves nobody's difference, neither in the form nor on saving.
        val input=OtherTreatInput("trip","b",Money(Currency.JPY,101),Money(Currency.JPY,101),"2026-10-10","晚饭",listOf("b","a"),TreatSplitMode.PERCENT,weights,"t")
        assertEquals(percent.friendBalances("trip"),percent.previewTreatBalances(input))
    }
    @Test fun takingPartInAFriendsTreatCountsAsShared() {
        val s=rejoined(TreatEntity("b","t","trip",null,"a",300,"JPY",300,"2026-10-10","午饭","EQUAL","{}"),mapOf("ME" to 100L,"a" to 100L,"b" to 100L))
        assertEquals(listOf("t"),s.sharedTreats("trip","b").map{it.id})
        assertEquals(0L,s.friendBalances("trip").first{it.friend.id=="b"}.difference)
        assertFalse(s.friendBalances("trip").first{it.friend.id=="b"}.hasHistory)
        assertEquals(-100L,s.friendBalances("trip").first{it.friend.id=="a"}.difference)
        val dinner=EventEntity("b","dinner","EXPENSE","bank","food",200,"JPY",200,"2026-10-10","","")
        val balanced=s.copy(events=listOf(dinner),treats=s.treats+s.treats.single().copy(
            id="mine",eventId=dinner.id,payerFriendId=null,amountMinor=200,baseMinor=200),
            allocations=s.allocations+s.allocations.filter{it.friendId!="b"}.map{it.copy(treatId="mine")})
        val pair=balanced.friendBalances("trip").first{it.friend.id=="a"}
        assertEquals(0L,pair.difference)
        assertTrue(pair.hasHistory)
    }
}
