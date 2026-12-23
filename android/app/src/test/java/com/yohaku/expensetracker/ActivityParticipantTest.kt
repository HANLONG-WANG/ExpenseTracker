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
}
