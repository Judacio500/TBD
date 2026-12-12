// Run with an authenticated database administrator using mongosh --file.
const target = db.getSiblingDB("yah_platform");
const uuid = {bsonType:"string", pattern:"^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$"};
const counter = {bsonType:"long", minimum:0, maximum:9007199254740991};
const date = {bsonType:"date"};
const object = {bsonType:"object"};

function schema(name, required, properties) {
    const validator = {
        $jsonSchema: {
            bsonType: "object",
            required: required,
            properties: properties
        }
    };

    const exists = target.getCollectionNames().includes(name);

    const command = {
        [exists ? "collMod" : "create"]: name,
        validator: validator,
        validationLevel: "strict",
        validationAction: "error"
    };

    const result = target.runCommand(command);

    if(Number(result.ok) !== 1) {
        throw new Error("Schema initialization failed: " + name);
    }

    print("Schema OK: " + name);
}

schema("worlds", ["_id","game_id","game_version","scene","created_at"], {_id:uuid,game_id:uuid,game_version:{bsonType:"string"},scene:object,created_at:date});
schema("snapshots", ["_id","room_id","seq","tick","world","captured_at"], {_id:uuid,room_id:uuid,seq:counter,tick:counter,world:object,captured_at:date});
schema("game_events", ["_id","room_id","tick","name","data","public","created_at"], {_id:uuid,room_id:uuid,tick:counter,name:{bsonType:"string"},data:object,public:{bsonType:"bool"},created_at:date});
schema("telemetry", ["_id","kind","value","unit","recorded_at"], {_id:uuid,room_id:uuid,kind:{bsonType:"string"},value:{bsonType:["int","long","double","decimal"]},unit:{bsonType:"string"},recorded_at:date});
target.worlds.createIndex({game_id:1,game_version:1},{unique:true});
target.snapshots.createIndex({room_id:1,seq:1},{unique:true});
target.game_events.createIndex({room_id:1,created_at:1});
target.game_events.createIndex({name:1,created_at:1});
target.telemetry.createIndex({kind:1,recorded_at:1});
