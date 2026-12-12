const target = db.getSiblingDB("yah_platform");
function privilege(collection, actions) { return {resource:{db:"yah_platform",collection:collection},actions:actions}; }
function role(name, privileges) {
    if(target.getRole(name)) target.updateRole(name,{privileges:privileges,roles:[]});
    else target.createRole({role:name,privileges:privileges,roles:[]});
}
role("yah_server",[privilege("worlds",["find"]),privilege("snapshots",["find","insert","update"]),privilege("game_events",["find","insert","update"]),privilege("telemetry",["insert"])]);
role("yah_admin",[privilege("worlds",["find","insert","update","remove"]),privilege("snapshots",["find"]),privilege("game_events",["find"]),privilege("telemetry",["find"])]);
role("yah_readonly",[privilege("worlds",["find"]),privilege("snapshots",["find"]),privilege("game_events",["find"]),privilege("telemetry",["find"])]);
// Create separate database users interactively (see setup guide). Mongo roles cannot enforce draft status across PostgreSQL.
