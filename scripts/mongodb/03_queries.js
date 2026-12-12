const target = db.getSiblingDB("yah_platform");
printjson(target.game_events.aggregate([
    {$group:{_id:{room_id:"$room_id",name:"$name"},events:{$sum:1},first:{$min:"$created_at"},last:{$max:"$created_at"}}},
    {$sort:{events:-1}}
]).toArray());
printjson(target.game_events.aggregate([
    {$group:{_id:{day:{$dateTrunc:{date:"$created_at",unit:"day",timezone:"UTC"}},name:"$name"},total:{$sum:1},public_events:{$sum:{$cond:["$public",1,0]}}}},
    {$sort:{"_id.day":1,total:-1}}
]).toArray());
