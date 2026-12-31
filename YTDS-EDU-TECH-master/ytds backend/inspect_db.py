
import asyncio
from app.supabase_client import get_supabase

async def inspect_schema():
    supabase = get_supabase()
    try:
        # Attempt to select from student_profiles to see if it exists
        response = supabase.table("student_profiles").select("*").limit(1).execute()
        print("Table 'student_profiles' exists.")
    except Exception as e:
        if "does not exist" in str(e):
            print("Table 'student_profiles' does not exist.")
        else:
            print(f"Error checking 'student_profiles': {e}")

    try:
        # Check for any other tables
        # Note: supabase-py doesn't have a direct list_tables, but we can try common names
        for table in ["users", "profiles", "students"]:
            try:
                supabase.table(table).select("*").limit(1).execute()
                print(f"Table '{table}' exists.")
            except:
                pass
    except Exception as e:
        print(f"Error listing tables: {e}")

if __name__ == "__main__":
    asyncio.run(inspect_schema())
