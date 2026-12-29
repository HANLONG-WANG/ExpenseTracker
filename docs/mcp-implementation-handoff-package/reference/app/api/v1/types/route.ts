import {auth, HttpError} from '@/lib/service';
import {TYPES,travelProfile} from '@/lib/protocol';

export const dynamic='force-dynamic';

export async function GET(request:Request) {
 try {
  await auth(request);
  return Response.json({...TYPES,profiles:{"travel-v1":travelProfile}},{headers:{'Cache-Control':'private, no-store'}});
 } catch(error) {
  if(error instanceof HttpError)return Response.json({error:error.message},{status:error.status});
  throw error;
 }
}
