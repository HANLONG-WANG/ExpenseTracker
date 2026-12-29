import {sqliteTable,text,integer,primaryKey,uniqueIndex,index} from 'drizzle-orm/sqlite-core';
export const tasks=sqliteTable('tasks',{id:text().primaryKey(),owner:text().notNull(),type:text().notNull(),title:text().notNull(),instructions:text().notNull(),status:text().notNull(),context:text().notNull(),inputRevision:integer().notNull(),idempotency:text().notNull(),requestHash:text().notNull(),createdAt:text().notNull(),updatedAt:text().notNull()},t=>[uniqueIndex('task_owner_key').on(t.owner,t.idempotency)]);
export const files=sqliteTable('files',{id:text().primaryKey(),taskId:text().notNull(),owner:text().notNull(),role:text().notNull(),name:text().notNull(),mime:text().notNull(),size:integer().notNull(),sha256:text().notNull(),objectKey:text().notNull(),createdAt:text().notNull()},t=>[uniqueIndex('file_dedupe').on(t.taskId,t.role,t.name,t.sha256)]);
export const results=sqliteTable('results',{id:text().primaryKey(),taskId:text().notNull(),owner:text().notNull(),version:integer().notNull(),inputRevision:integer().notNull(),fileId:text().notNull(),summary:text().notNull(),validation:text().notNull(),state:text().notNull(),createdAt:text().notNull()},t=>[uniqueIndex('result_version').on(t.taskId,t.version)]);
export const events=sqliteTable('events',{id:text().primaryKey(),taskId:text().notNull(),owner:text().notNull(),message:text().notNull(),createdAt:text().notNull()});
export const devices=sqliteTable('devices',{id:text().primaryKey(),owner:text().notNull(),name:text().notNull(),tokenHash:text().notNull(),active:integer().notNull(),createdAt:text().notNull(),lastUsed:text()});

export const mcpSubscriptions=sqliteTable('mcp_subscriptions',{
 id:text().primaryKey(),owner:text().notNull(),url:text().notNull(),taskType:text().notNull(),secret:text().notNull(),
 previousSecret:text(),previousUntil:integer().notNull(),expiresAt:integer().notNull(),verifiedAt:integer().notNull(),active:integer().notNull(),
},t=>[index('mcp_subscriptions_owner').on(t.owner)]);
export const mcpDeliveries=sqliteTable('mcp_deliveries',{
 id:text().primaryKey(),subscriptionId:text().notNull(),taskId:text().notNull(),owner:text().notNull(),inputRevision:integer().notNull(),eventId:text().notNull(),
 payload:text().notNull(),state:text().notNull(),attempts:integer().notNull(),nextAttempt:integer().notNull(),lastError:text(),
},t=>[index('mcp_deliveries_pending').on(t.state,t.nextAttempt)]);

export const sealedInput=sqliteTable('sealed_input',{
 owner:text().notNull(),
 taskId:text().notNull(),
 submissionId:text().notNull(),
 previousSubmissionId:text(),
 inputRevision:integer().notNull(),
 inputSetHash:text().notNull(),
 manifest:text().notNull(),
},t=>[primaryKey({columns:[t.owner,t.taskId,t.submissionId]}),uniqueIndex('sealed_input_unique').on(t.owner,t.taskId,t.inputRevision)]);

export const travelUploads=sqliteTable('travel_uploads',{
 owner:text().notNull(),
 taskId:text().notNull(),
 uploadId:text().notNull(),
 submissionId:text().notNull(),
 inputRevision:integer().notNull(),
 inputSetHash:text().notNull(),
 idempotencyKey:text().notNull(),
 declaration:text().notNull(),
 state:text().notNull(),
 expiresAt:integer().notNull(),
 resultId:text(),
},t=>[primaryKey({columns:[t.owner,t.uploadId]}),uniqueIndex('travel_uploads_unique').on(t.owner,t.taskId,t.idempotencyKey)]);

export const travelParts=sqliteTable('travel_parts',{
 owner:text().notNull(),
 uploadId:text().notNull(),
 artifactId:text().notNull(),
 partIndex:integer().notNull(),
 offset:integer().notNull(),
 bytes:integer().notNull(),
 sha256:text().notNull(),
 objectKey:text().notNull(),
},t=>[primaryKey({columns:[t.owner,t.uploadId,t.artifactId,t.partIndex]})]);

export const resultArtifacts=sqliteTable('result_artifacts',{
 owner:text().notNull(),
 taskId:text().notNull(),
 resultId:text().notNull(),
 artifactId:text().notNull(),
 partIndex:integer().notNull(),
 fileId:text().notNull(),
},t=>[primaryKey({columns:[t.resultId,t.artifactId,t.partIndex]}),uniqueIndex('result_artifacts_unique').on(t.fileId)]);
export const travelAck=sqliteTable('travel_ack',{
 owner:text().notNull(),taskId:text().notNull(),resultId:text().notNull(),status:text().notNull(),createdAt:text().notNull()
},t=>[primaryKey({columns:[t.owner,t.taskId,t.resultId,t.status]})]);
