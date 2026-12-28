import {auth, HttpError} from '@/lib/service';
import {TYPES} from '@/lib/protocol';

export const dynamic='force-dynamic';

export async function GET(request:Request) {
 try {
  await auth(request);
  return Response.json(TYPES,{headers:{'Cache-Control':'private, no-store'}});
 } catch(error) {
  if(error instanceof HttpError)return Response.json({error:error.message},{status:error.status});
  throw error;
 }
}
