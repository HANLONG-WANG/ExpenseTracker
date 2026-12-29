package com.yohaku.expensetracker.data.travel

import com.yohaku.expensetracker.domain.travel.*


private fun PlaceRevision.privatePlace()=listOf(fields.name,fields.localName,fields.category).any{
    it.trim().lowercase() in setOf("家","自宅","住家","住所","住宅","私人","私人位置","私宅","home","private","会社","工作地点")
}

/** Missing mask means the defaults shown by the picker. An explicit empty mask stays empty. */
internal fun TripScope.mask(rev:PlaceRevision,available:List<ProjectedField>,purpose:Use):Set<String>{
    fields[rev.id]?.let{return it}
    if(rev.privatePlace())return emptySet()
    return available.filter{f->
        (f.origin in setOf("USER","OWNER","OPEN","MERCHANT")||risk&&f.origin=="GOOGLE_PLACES")&&
            (f.path in setOf("name","localName")&&!f.sensitive||f.path=="coordinates"&&purpose==Use.TRIP&&f.origin!="MERCHANT")
    }.map{it.path}.toSet()
}

internal typealias NameReview=(String,String)->Unit

internal class SharedPlaces(private val revisions:List<PlaceRevision>,val fields:Map<String,List<ProjectedField>>,
    private val restricted:Set<String>,private val review:NameReview?){
    val masks=fields.mapValues{it.value.map{v->v.path}.toSet()}
    private val granted=fields.values.flatten().map{it.value}.toSet()
    // Review only independently entered text. A selected value belongs to its own revision,
    // even when another location shares its name or uses it as part of an address.
    private val privateNames=revisions.filter{it.privatePlace()}.flatMap{listOf(it.fields.name,it.fields.localName)}.toSet()
    private val names=buildSet{
        for(r in revisions)for(k in listOf("name","localName")){
            val value=r.fields.values()[k]?:continue
            if(value.isNotBlank()&&value !in granted)add(value)
        }
    }
    private val sensitive=buildSet{
        for(r in revisions)for((key,value) in r.fields.values()){
            if(value.isBlank()||value in granted)continue
            when(key){
                "address"->if(value.length>=6&&value.any(Char::isDigit))add(value)
                "phone","mapUri","website"->if(value.length>=5)add(value)
                "coordinates"->{
                    add(value)
                    val decimals=value.split(',').map{java.math.BigDecimal.valueOf(it.toLong(),7).stripTrailingZeros().toPlainString()}
                    add(decimals.joinToString(","));add(decimals.joinToString(", "))
                    addAll(decimals.filter{it.length>=6})
                }
            }
        }
    }
    private val visibleNames=fields.values.flatten().filter{it.path=="name"||it.path=="localName"}.map{it.value}.distinct()
    private fun inspect(raw:String,collect:NameReview?,selectedField:Boolean=false){
        if(raw.isBlank())return
        val text=if('%' in raw)android.net.Uri.decode(raw.replace('+',' '))else raw
        fun block(match:String):Nothing=throw IllegalArgumentException(
            "含未选地点资料「$match」，请改写文字、排除资料或核对字段授权 / 未選択の場所情報「$match」を編集・除外するか、許可範囲を確認してください")
        sensitive.firstOrNull{text.contains(it,true)}?.let{block(it)}
        for(name in names){
            if(selectedField&&name !in privateNames)continue
            var at=text.indexOf(name,ignoreCase=true)
            while(at>=0){
                val end=at+name.length
                val separated=text.getOrNull(at-1)?.isLetterOrDigit()!=true&&text.getOrNull(end)?.isLetterOrDigit()!=true
                if((name.length>=3||separated)&&visibleNames.none{v->
                    val first=v.indexOf(name,ignoreCase=true)
                    first>=0&&at>=first&&text.regionMatches(at-first,v,0,v.length,true)
                }){
                    if(name in restricted||collect==null)block(name)
                    collect(name,text.substring((at-18).coerceAtLeast(0),(end+18).coerceAtMost(text.length)))
                    break
                }
                at=text.indexOf(name,end,true)
            }
        }
    }
    fun checked(value:String):String=value.also{inspect(it,review)}
    fun reviewInput(value:String,collect:NameReview)=inspect(value,collect)
    fun checkSelected(value:String)=inspect(value,null,true)
    fun checkText(file:java.io.File,label:String,collect:NameReview?=review){
        val overlap=((names+sensitive).maxOfOrNull{it.length}?:return)*9+12
        file.bufferedReader().use{input->
            val block=CharArray(32768)
            var carry=""
            while(true){
                val count=input.read(block)
                if(count<0)break
                val text=carry+block.concatToString(0,count)
                try{inspect(text,collect)}catch(e:IllegalArgumentException){
                    throw IllegalArgumentException("$label · ${e.message}",e)
                }
                carry=text.takeLast(overlap)
            }
        }
    }
    fun title(value:String,rev:String?,fallback:String):String{
        val r=revisions.firstOrNull{it.id==rev}
        if(r!=null&&value in r.fields.values().values)return fields[rev]?.find{it.value==value}?.value?:fallback
        return checked(value)
    }
    fun absent(rev:String?)=rev!=null&&fields[rev].orEmpty().none{it.path=="name"||it.path=="localName"}
}

internal suspend fun TravelRepository.sharing(revs:List<PlaceRevision>,scope:TripScope,use:Use,review:NameReview?=null,priorGrants:Boolean=false):SharedPlaces{
    val restricted=mutableSetOf<String>()
    val selected=revs.associate{r->
        val available=project(r,OutboundSelection(use,r.id,allPlaceFields,allPlaceFields,scope.risk)).fields
        for((path,value) in r.fields.values())if(path in setOf("name","localName")&&
            (r.privatePlace()||available.none{it.path==path&&!it.sensitive&&it.origin in setOf("USER","OWNER","MERCHANT","OPEN")})){
            restricted+=value
        }
        val mask=scope.mask(r,available,use)
        if(!priorGrants)require(mask.all{k->available.any{it.path==k}}){"地点授权或版本已改变，请重新选择 / 場所の許可または版を再確認してください · "+r.fields.name}
        r.id to available.filter{it.path in mask}
    }
    val view=SharedPlaces(revs,selected,restricted,review)
    if(!priorGrants)for(list in selected.values)for(field in list){
        if(field.path !in setOf("name","localName","coordinates"))view.checkSelected(field.value)
        if(field.origin in setOf("GOOGLE_PLACES","MERCHANT","OPEN"))view.checkSelected(field.attribution)
    }
    return view
}
