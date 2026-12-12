// Executed by the official MongoDB image after schema and role initialization.
const target = db.getSiblingDB("yah_platform");
const accounts = {
    yah_server: "MONGO_SERVER_PASSWORD",
    yah_admin: "MONGO_ADMIN_PASSWORD",
    yah_readonly: "MONGO_READONLY_PASSWORD"
};
for(const [name, variable] of Object.entries(accounts)) {
    const password = process.env[variable];
    if(!password) throw new Error("Missing environment variable " + variable);
    target.createUser({user:name, pwd:password, roles:[{role:name, db:"yah_platform"}]});
}
