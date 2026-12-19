import { redirect } from 'next/navigation';

export default function WaiterLegacyRedirectPage() {
  redirect('/wait/tables');
}
